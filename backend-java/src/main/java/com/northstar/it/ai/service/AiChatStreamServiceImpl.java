package com.northstar.it.ai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.ai.config.AiProperties;
import com.northstar.it.ai.config.AiStreamConfig;
import com.northstar.it.ai.dto.SendMessageRequest;
import com.northstar.it.ai.entity.AiConversation;
import com.northstar.it.ai.entity.AiMessage;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.integration.ChatStreamHandle;
import com.northstar.it.common.integration.PythonClient;
import com.northstar.it.common.integration.dto.PythonChatRequest;
import com.northstar.it.common.integration.dto.SseLine;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.common.security.SecurityUtils;
import com.northstar.it.ticket.service.TicketService;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 流式问答实现。
 *
 * <p>事件协议（与 Python /chat/stream 一致）：{@code message}（增量）、{@code citation}、{@code done}、{@code error}。
 * Java 原样转发 message / citation；收到 done 后落库助手消息并发送带 assistantMessageId 的 done；
 * 上游异常或连接失败时先发 error 再发 done 并关闭连接。</p>
 */
@Service
public class AiChatStreamServiceImpl implements AiChatStreamService {

    private static final Logger log = LoggerFactory.getLogger(AiChatStreamServiceImpl.class);

    static final long EMITTER_TIMEOUT_MS = 60_000L;
    static final long WAIT_SECONDS = 55L;

    static final String EVENT_MESSAGE = "message";
    static final String EVENT_CITATION = "citation";
    static final String EVENT_DONE = "done";
    static final String EVENT_ERROR = "error";

    private static final String AI_ERROR_MESSAGE = "AI 服务暂不可用";

    private final AiConversationService conversationService;
    private final AiMessageWriter messageWriter;
    private final AiRateLimiter rateLimiter;
    private final AiChatSupport chatSupport;
    private final PythonClient pythonClient;
    private final AiProperties aiProperties;
    private final ObjectMapper objectMapper;
    private final TicketService ticketService;
    private final Executor aiStreamExecutor;

    public AiChatStreamServiceImpl(AiConversationService conversationService, AiMessageWriter messageWriter,
            AiRateLimiter rateLimiter, AiChatSupport chatSupport, PythonClient pythonClient,
            AiProperties aiProperties, ObjectMapper objectMapper, TicketService ticketService,
            @Qualifier(AiStreamConfig.EXECUTOR_NAME) Executor aiStreamExecutor) {
        this.conversationService = conversationService;
        this.messageWriter = messageWriter;
        this.rateLimiter = rateLimiter;
        this.chatSupport = chatSupport;
        this.pythonClient = pythonClient;
        this.aiProperties = aiProperties;
        this.objectMapper = objectMapper;
        this.ticketService = ticketService;
        this.aiStreamExecutor = aiStreamExecutor;
    }

    @Override
    public SseEmitter stream(Long conversationId, SendMessageRequest request) {
        // 归属校验、参数校验与限流同步完成，失败直接返回对应业务错误而不是先建立流
        LoginUser user = SecurityUtils.currentUser();
        AiConversation conversation = conversationService.getOwned(conversationId);
        String content = AiChatSupport.normalizeContent(request.getContent());
        if (request.getTicketId() != null) {
            ticketService.getVisibleTicket(request.getTicketId());
        }
        rateLimiter.check(user.getUserId());
        String traceId = chatSupport.currentTraceId();

        SseEmitter emitter = new SseEmitter(EMITTER_TIMEOUT_MS);
        SseSink sink = new EmitterSseSink(emitter);
        StreamContext context = new StreamContext(objectMapper);
        // 客户端断开 / 超时 / 容器错误都必须关闭上游，避免线程继续读取
        emitter.onCompletion(context::close);
        emitter.onTimeout(() -> {
            context.close();
            completeSink(sink);
        });
        emitter.onError(ex -> context.close());

        try {
            aiStreamExecutor.execute(() -> runGuarded(conversation, content, request.getTicketId(), user,
                    traceId, sink, context));
        } catch (RejectedExecutionException ex) {
            context.close();
            log.warn("流式问答线程池已满，拒绝请求 conversationId={}", conversation.getId());
            throw new BizException(ErrorCode.AI_UNAVAILABLE, "AI 助手繁忙，请稍后重试");
        }
        return emitter;
    }

    private void runGuarded(AiConversation conversation, String content, Long ticketId, LoginUser user,
            String traceId, SseSink sink, StreamContext context) {
        try {
            process(conversation, content, ticketId, user, traceId, sink, context);
        } catch (RuntimeException ex) {
            log.error("流式问答处理异常 conversationId={}", conversation.getId(), ex);
            writeErrorAndDone(sink, context, null);
        } finally {
            context.close();
        }
    }

    void process(AiConversation conversation, String content, Long ticketId, LoginUser user, String traceId,
            SseSink sink, StreamContext context) {
        long startedAt = System.currentTimeMillis();
        AiMessage userMessage = messageWriter.appendUserMessage(conversation.getId(), content);
        List<AiMessage> history = messageWriter.recentHistory(conversation.getId(),
                aiProperties.getHistoryLimit());
        String mode = chatSupport.resolveMode(conversation.getMode(), ticketId);
        String runNo = chatSupport.startRun(user, conversation.getId(), content);
        PythonChatRequest payload = new PythonChatRequest(conversation.getId(),
                chatSupport.toHistory(history), chatSupport.userContext(user), ticketId, mode, traceId, runNo);

        ChatStreamHandle handle;
        try {
            handle = pythonClient.streamChat(payload, line -> handleEvent(line, sink, context));
        } catch (RuntimeException ex) {
            log.warn("流式问答启动失败 conversationId={} error={}", conversation.getId(),
                    ex.getClass().getSimpleName());
            finishWithFailure(sink, context, runNo, AI_ERROR_MESSAGE, elapsed(startedAt));
            return;
        }
        context.attach(handle);
        boolean finished = handle.await(Duration.ofSeconds(WAIT_SECONDS));
        if (!finished) {
            log.warn("流式问答等待上游超时 conversationId={}", conversation.getId());
        }
        context.close();

        long latencyMs = elapsed(startedAt);
        if (context.isClientGone()) {
            chatSupport.cancelRun(runNo, "客户端断开", latencyMs);
            log.info("SSE 客户端已断开，取消上游调用 conversationId={}", conversation.getId());
            return;
        }
        if (!context.isDoneReceived()) {
            String reason = context.getUpstreamError() != null ? AI_ERROR_MESSAGE
                    : (finished ? "AI 服务未返回完成事件" : "AI 服务响应超时");
            log.warn("流式问答未正常完成 conversationId={} reason={}", conversation.getId(), reason);
            finishWithFailure(sink, context, runNo, reason, latencyMs);
            return;
        }
        finishWithSuccess(sink, context, conversation, userMessage, runNo, traceId, latencyMs);
    }

    private void handleEvent(SseLine line, SseSink sink, StreamContext context) {
        if (context.isClientGone() || context.isDoneReceived() || context.getUpstreamError() != null) {
            return;
        }
        String event = line.event() == null ? "" : line.event();
        try {
            switch (event) {
                case EVENT_MESSAGE -> {
                    context.appendDelta(context.deltaOf(line.data()));
                    sink.send(EVENT_MESSAGE, line.data());
                }
                case EVENT_CITATION -> {
                    context.addCitation(line.data());
                    sink.send(EVENT_CITATION, line.data());
                }
                case EVENT_DONE -> {
                    context.applyDonePayload(line.data());
                    context.markDone();
                    // 收到终态事件立即停止读取上游，避免读线程长时间空转
                    context.close();
                }
                case EVENT_ERROR -> {
                    context.markUpstreamError(context.messageOf(line.data()));
                    context.close();
                }
                default -> log.debug("忽略未知 SSE 事件 event={}", event);
            }
        } catch (IOException | IllegalStateException ex) {
            context.markClientGone();
            context.close();
            log.info("SSE 客户端已断开，停止读取上游流");
        }
    }

    private void finishWithSuccess(SseSink sink, StreamContext context, AiConversation conversation,
            AiMessage userMessage, String runNo, String traceId, long latencyMs) {
        String answer = context.getAnswer();
        boolean degraded = context.isDegraded();
        AiMessage assistant;
        try {
            assistant = messageWriter.appendAssistantMessage(conversation.getId(), answer,
                    context.citationsJson(), context.getModelName(), context.getPromptTokens(),
                    context.getCompletionTokens(), latencyMs, traceId);
            messageWriter.updateConversationStats(conversation, userMessage.getContent(), 2);
        } catch (RuntimeException ex) {
            log.error("保存流式回答失败 conversationId={}", conversation.getId(), ex);
            writeErrorAndDone(sink, context, runNo);
            return;
        }
        chatSupport.completeRun(runNo, "SUCCESS", Map.of(
                "contentLength", answer.length(),
                "citationCount", context.citationCount(),
                "degraded", degraded), null, latencyMs, null);
        if (!context.markResponseSent()) {
            return;
        }
        Map<String, Object> done = new LinkedHashMap<>();
        done.put("assistantMessageId", assistant.getId());
        done.put("runNo", runNo);
        done.put("degraded", degraded);
        try {
            sink.send(EVENT_DONE, toJson(done));
        } catch (IOException | IllegalStateException ex) {
            log.info("SSE 客户端已断开，done 事件未送达 conversationId={}", conversation.getId());
        }
        completeSink(sink);
    }

    private void finishWithFailure(SseSink sink, StreamContext context, String runNo, String reason,
            long latencyMs) {
        chatSupport.failRun(runNo, reason, latencyMs);
        writeErrorAndDone(sink, context, runNo);
    }

    /**
     * 先 error 后 done，再关闭连接；客户端已断开时只记录日志。
     */
    private void writeErrorAndDone(SseSink sink, StreamContext context, String runNo) {
        if (context.isClientGone() || !context.markResponseSent()) {
            return;
        }
        try {
            sink.send(EVENT_ERROR, toJson(Map.of("code", ErrorCode.AI_UNAVAILABLE.getCode(),
                    "message", AI_ERROR_MESSAGE)));
            Map<String, Object> done = new LinkedHashMap<>();
            done.put("assistantMessageId", null);
            done.put("runNo", runNo);
            sink.send(EVENT_DONE, toJson(done));
        } catch (IOException | IllegalStateException ex) {
            log.info("SSE 客户端已断开，错误事件未送达");
        } finally {
            completeSink(sink);
        }
    }

    private static void completeSink(SseSink sink) {
        try {
            sink.complete();
        } catch (RuntimeException ex) {
            log.debug("关闭 SSE 连接失败 error={}", ex.getClass().getSimpleName());
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            log.warn("SSE 事件序列化失败 error={}", ex.getClass().getSimpleName());
            return "{}";
        }
    }

    private static long elapsed(long startedAt) {
        return Math.max(0L, System.currentTimeMillis() - startedAt);
    }

    /**
     * 单次流式会话的可变状态：增量回答、引用、终态标记与上游句柄。
     */
    static final class StreamContext {

        private static final Logger log = LoggerFactory.getLogger(StreamContext.class);

        private final ObjectMapper objectMapper;
        private final AtomicBoolean doneReceived = new AtomicBoolean(false);
        private final AtomicBoolean clientGone = new AtomicBoolean(false);
        private final AtomicBoolean responseSent = new AtomicBoolean(false);
        private final AtomicReference<String> upstreamError = new AtomicReference<>();
        private final StringBuilder answer = new StringBuilder();
        private final List<JsonNode> citations = Collections.synchronizedList(new ArrayList<>());
        private volatile ChatStreamHandle handle;
        private volatile String modelName;
        private volatile Integer promptTokens;
        private volatile Integer completionTokens;
        private volatile boolean degraded;

        StreamContext(ObjectMapper objectMapper) {
            this.objectMapper = objectMapper;
        }

        void attach(ChatStreamHandle handle) {
            this.handle = handle;
        }

        void close() {
            ChatStreamHandle current = this.handle;
            if (current != null) {
                current.close();
            }
        }

        boolean isDoneReceived() {
            return doneReceived.get();
        }

        void markDone() {
            doneReceived.set(true);
        }

        boolean isClientGone() {
            return clientGone.get();
        }

        void markClientGone() {
            clientGone.set(true);
        }

        boolean markResponseSent() {
            return responseSent.compareAndSet(false, true);
        }

        String getUpstreamError() {
            return upstreamError.get();
        }

        void markUpstreamError(String message) {
            upstreamError.set(message == null ? AI_ERROR_MESSAGE : message);
        }

        void appendDelta(String delta) {
            if (delta != null && !delta.isEmpty()) {
                answer.append(delta);
            }
        }

        String getAnswer() {
            return answer.toString();
        }

        void addCitation(String data) {
            if (data == null || data.isBlank()) {
                return;
            }
            try {
                citations.add(objectMapper.readTree(data));
            } catch (JsonProcessingException ex) {
                log.debug("引用事件无法解析，已忽略");
            }
        }

        int citationCount() {
            return citations.size();
        }

        String citationsJson() {
            List<JsonNode> snapshot;
            synchronized (citations) {
                snapshot = new ArrayList<>(citations);
            }
            if (snapshot.isEmpty()) {
                return "[]";
            }
            try {
                return objectMapper.writeValueAsString(snapshot);
            } catch (JsonProcessingException ex) {
                log.warn("引用来源序列化失败，已忽略引用");
                return "[]";
            }
        }

        String getModelName() {
            return modelName;
        }

        Integer getPromptTokens() {
            return promptTokens;
        }

        Integer getCompletionTokens() {
            return completionTokens;
        }

        boolean isDegraded() {
            return degraded;
        }

        /**
         * 宽松解析 Python done 事件中的可选字段，缺失时沿用已累计的增量内容。
         */
        void applyDonePayload(String data) {
            if (data == null || data.isBlank()) {
                return;
            }
            JsonNode root;
            try {
                root = objectMapper.readTree(data);
            } catch (JsonProcessingException ex) {
                log.debug("done 事件无法解析，忽略可选字段");
                return;
            }
            if (root.path("modelName").isTextual()) {
                modelName = root.path("modelName").asText();
            }
            if (root.path("degraded").isBoolean()) {
                degraded = root.path("degraded").asBoolean();
            }
            JsonNode usage = root.path("tokenUsage");
            if (usage.isObject()) {
                if (usage.path("prompt").isNumber()) {
                    promptTokens = usage.path("prompt").asInt();
                }
                if (usage.path("completion").isNumber()) {
                    completionTokens = usage.path("completion").asInt();
                }
            }
            // Python 在 done 中携带最终完整回答；模型中途失败被降级替换时，
            // 以终态内容覆盖已转发的增量，保证落库内容与最终回答一致
            String finalContent = root.path("content").isTextual() ? root.path("content").asText() : "";
            if (!finalContent.isEmpty()) {
                answer.setLength(0);
                answer.append(finalContent);
            }
            JsonNode citationsNode = root.path("citations");
            if (citations.isEmpty() && citationsNode.isArray()) {
                citationsNode.forEach(item -> citations.add(item));
            }
        }

        String deltaOf(String data) {
            if (data == null || data.isBlank()) {
                return "";
            }
            try {
                JsonNode root = objectMapper.readTree(data);
                if (root.isObject() && root.path("delta").isTextual()) {
                    return root.path("delta").asText();
                }
                return "";
            } catch (JsonProcessingException ex) {
                return "";
            }
        }

        String messageOf(String data) {
            if (data == null || data.isBlank()) {
                return AI_ERROR_MESSAGE;
            }
            try {
                JsonNode root = objectMapper.readTree(data);
                String message = root.path("message").asText("");
                return message.isBlank() ? AI_ERROR_MESSAGE : message;
            } catch (JsonProcessingException ex) {
                return AI_ERROR_MESSAGE;
            }
        }
    }

    /**
     * SseEmitter 输出实现：生产环境唯一写入入口。
     */
    private static final class EmitterSseSink implements SseSink {

        private final SseEmitter emitter;

        private EmitterSseSink(SseEmitter emitter) {
            this.emitter = emitter;
        }

        @Override
        public void send(String event, String data) throws IOException {
            emitter.send(SseEmitter.event().name(event).data(data, MediaType.APPLICATION_JSON));
        }

        @Override
        public void complete() {
            emitter.complete();
        }
    }
}
