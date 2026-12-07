package com.northstar.it.ai.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.ai.config.AiProperties;
import com.northstar.it.ai.dto.SendMessageRequest;
import com.northstar.it.ai.entity.AiConversation;
import com.northstar.it.ai.entity.AiMessage;
import com.northstar.it.ai.vo.CitationVO;
import com.northstar.it.ai.vo.SendMessageVO;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.integration.PythonClient;
import com.northstar.it.common.integration.dto.PythonChatRequest;
import com.northstar.it.common.integration.dto.PythonChatResponse;
import com.northstar.it.common.integration.dto.PythonCitation;
import com.northstar.it.common.integration.dto.PythonTokenUsage;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.common.security.SecurityUtils;
import com.northstar.it.ticket.service.TicketService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * 同步问答实现。
 *
 * <p>事务边界：本方法不开启事务，用户消息与助手消息各自由 {@link AiMessageWriter} 以独立事务提交，
 * 避免调用 Python 时长期占用数据库连接。</p>
 */
@Service
public class AiChatServiceImpl implements AiChatService {

    private static final Logger log = LoggerFactory.getLogger(AiChatServiceImpl.class);

    private static final int MAX_ERROR_LENGTH = 300;

    private final AiConversationService conversationService;
    private final AiMessageWriter messageWriter;
    private final AiRateLimiter rateLimiter;
    private final AiChatSupport chatSupport;
    private final PythonClient pythonClient;
    private final AiProperties aiProperties;
    private final ObjectMapper objectMapper;
    private final TicketService ticketService;

    public AiChatServiceImpl(AiConversationService conversationService, AiMessageWriter messageWriter,
            AiRateLimiter rateLimiter, AiChatSupport chatSupport, PythonClient pythonClient,
            AiProperties aiProperties, ObjectMapper objectMapper, TicketService ticketService) {
        this.conversationService = conversationService;
        this.messageWriter = messageWriter;
        this.rateLimiter = rateLimiter;
        this.chatSupport = chatSupport;
        this.pythonClient = pythonClient;
        this.aiProperties = aiProperties;
        this.objectMapper = objectMapper;
        this.ticketService = ticketService;
    }

    @Override
    public SendMessageVO sendMessage(Long conversationId, SendMessageRequest request) {
        LoginUser user = SecurityUtils.currentUser();
        AiConversation conversation = conversationService.getOwned(conversationId);
        String content = AiChatSupport.normalizeContent(request.getContent());
        if (request.getTicketId() != null) {
            // 工单上下文复用数据范围校验，越权直接 40302
            ticketService.getVisibleTicket(request.getTicketId());
        }
        rateLimiter.check(user.getUserId());

        AiMessage userMessage = messageWriter.appendUserMessage(conversation.getId(), content);
        List<AiMessage> history = messageWriter.recentHistory(conversation.getId(),
                aiProperties.getHistoryLimit());
        String mode = chatSupport.resolveMode(conversation.getMode(), request.getTicketId());
        String runNo = chatSupport.startRun(user, conversation.getId(), content);
        String traceId = chatSupport.currentTraceId();
        PythonChatRequest payload = new PythonChatRequest(conversation.getId(),
                chatSupport.toHistory(history), chatSupport.userContext(user), request.getTicketId(), mode,
                traceId, runNo);

        long startedAt = System.currentTimeMillis();
        PythonChatResponse response;
        try {
            response = pythonClient.chat(payload);
        } catch (RuntimeException ex) {
            long latencyMs = System.currentTimeMillis() - startedAt;
            log.warn("同步问答失败 conversationId={} error={}", conversation.getId(),
                    ex.getClass().getSimpleName());
            chatSupport.failRun(runNo, errorSummary(ex), latencyMs);
            throw new BizException(ErrorCode.AI_UNAVAILABLE, "AI 服务暂不可用");
        }
        if (response == null || !StringUtils.hasText(response.content())) {
            long latencyMs = System.currentTimeMillis() - startedAt;
            log.warn("同步问答返回空回答 conversationId={}", conversation.getId());
            chatSupport.failRun(runNo, "AI 服务返回空回答", latencyMs);
            throw new BizException(ErrorCode.AI_UNAVAILABLE, "AI 服务暂不可用");
        }

        long latencyMs = response.latencyMs() == null
                ? System.currentTimeMillis() - startedAt : response.latencyMs();
        boolean degraded = Boolean.TRUE.equals(response.degraded());
        List<CitationVO> citations = toCitations(response.citations());
        AiMessage assistant = messageWriter.appendAssistantMessage(conversation.getId(), response.content(),
                toJson(response.citations()), response.modelName(),
                promptTokens(response.tokenUsage()), completionTokens(response.tokenUsage()), latencyMs,
                traceId);
        messageWriter.updateConversationStats(conversation, content, 2);
        chatSupport.completeRun(runNo, "SUCCESS", Map.of(
                "contentLength", response.content().length(),
                "citationCount", citations.size(),
                "degraded", degraded), null, latencyMs, response.steps());
        return new SendMessageVO(userMessage.getId(), assistant.getId(), response.content(), citations,
                response.modelName(), latencyMs, runNo, degraded);
    }

    private List<CitationVO> toCitations(List<PythonCitation> citations) {
        if (citations == null || citations.isEmpty()) {
            return List.of();
        }
        List<CitationVO> result = new ArrayList<>(citations.size());
        for (PythonCitation citation : citations) {
            if (citation == null) {
                continue;
            }
            result.add(new CitationVO(citation.documentId(), citation.documentTitle(),
                    citation.chunkIndex(), citation.score()));
        }
        return result;
    }

    private String toJson(List<PythonCitation> citations) {
        if (citations == null || citations.isEmpty()) {
            return "[]";
        }
        try {
            return objectMapper.writeValueAsString(citations);
        } catch (JsonProcessingException ex) {
            log.warn("引用来源序列化失败，已忽略引用");
            return "[]";
        }
    }

    private static Integer promptTokens(PythonTokenUsage usage) {
        return usage == null ? null : usage.prompt();
    }

    private static Integer completionTokens(PythonTokenUsage usage) {
        return usage == null ? null : usage.completion();
    }

    private static String errorSummary(RuntimeException ex) {
        String message = ex.getMessage() == null ? "" : ex.getMessage().replaceAll("[\\r\\n]", " ").trim();
        if (message.isEmpty()) {
            message = "AI 服务调用失败";
        }
        return message.length() > MAX_ERROR_LENGTH ? message.substring(0, MAX_ERROR_LENGTH) : message;
    }
}
