package com.northstar.it.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.agent.service.AgentRunService;
import com.northstar.it.ai.config.AiProperties;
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
import com.northstar.it.ticket.service.TicketService;
import java.io.IOException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class AiChatStreamServiceImplTest {

    private static final Long USER_ID = 10L;
    private static final Long CONVERSATION_ID = 7L;
    private static final String RUN_NO = "RUN-20261207-0009";
    private static final String TRACE_ID = "trace-stream-1";

    @Mock
    private AiConversationService conversationService;
    @Mock
    private AiMessageWriter messageWriter;
    @Mock
    private AiRateLimiter rateLimiter;
    @Mock
    private PythonClient pythonClient;
    @Mock
    private TicketService ticketService;
    @Mock
    private AgentRunService agentRunService;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private AiChatStreamServiceImpl service;
    private LoginUser user;

    @BeforeEach
    void setUp() {
        AiProperties aiProperties = new AiProperties();
        aiProperties.setHistoryLimit(10);
        AiChatSupport chatSupport = new AiChatSupport(agentRunService);
        service = new AiChatStreamServiceImpl(conversationService, messageWriter, rateLimiter, chatSupport,
                pythonClient, aiProperties, objectMapper, ticketService, Runnable::run);
        user = new LoginUser();
        user.setUserId(USER_ID);
        user.setRealName("张三");
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void successForwardsMessageCitationAndDoneInOrder() throws Exception {
        stubUserMessage();
        when(agentRunService.startRun(anyString(), anyString(), anyLong(), anyString(), anyLong(), anyMap()))
                .thenReturn(RUN_NO);
        ChatStreamHandle handle = mock(ChatStreamHandle.class);
        when(handle.await(any(Duration.class))).thenReturn(true);
        when(pythonClient.streamChat(any(PythonChatRequest.class), any()))
                .thenAnswer(invocation -> {
                    Consumer<SseLine> consumer = invocation.getArgument(1);
                    consumer.accept(new SseLine("message", "{\"delta\":\"根据\"}"));
                    consumer.accept(new SseLine("message", "{\"delta\":\"指南\"}"));
                    consumer.accept(new SseLine("citation",
                            "{\"documentId\":21,\"documentTitle\":\"VPN 指南\",\"chunkIndex\":3}"));
                    consumer.accept(new SseLine("done", "{\"modelName\":\"mock\",\"degraded\":false}"));
                    return handle;
                });
        when(messageWriter.appendAssistantMessage(eq(CONVERSATION_ID), anyString(), anyString(), anyString(),
                any(), any(), any(), anyString())).thenReturn(assistantMessage(102L));
        RecordingSink sink = new RecordingSink();

        service.process(conversation(), "VPN 连不上", null, user, TRACE_ID, sink, context());

        assertThat(sink.events).containsExactly("message", "message", "citation", "done");
        assertThat(sink.completed).isTrue();
        JsonNode done = objectMapper.readTree(sink.payloads.get(3));
        assertThat(done.path("assistantMessageId").asLong()).isEqualTo(102L);
        assertThat(done.path("runNo").asText()).isEqualTo(RUN_NO);
        assertThat(done.path("degraded").asBoolean()).isFalse();

        ArgumentCaptor<String> contentCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> citationsCaptor = ArgumentCaptor.forClass(String.class);
        verify(messageWriter).appendAssistantMessage(eq(CONVERSATION_ID), contentCaptor.capture(),
                citationsCaptor.capture(), eq("mock"), isNull(), isNull(), anyLong(), eq(TRACE_ID));
        assertThat(contentCaptor.getValue()).isEqualTo("根据指南");
        assertThat(citationsCaptor.getValue()).contains("documentId");
        verify(messageWriter).updateConversationStats(any(AiConversation.class), eq("VPN 连不上"), eq(2));
        verify(agentRunService).completeRun(eq(RUN_NO), eq("SUCCESS"), anyMap(), isNull(), anyLong(),
                isNull());
    }

    @Test
    void doneContentOverridesStreamedDeltasWhenAnswerReplaced() throws Exception {
        stubUserMessage();
        when(agentRunService.startRun(anyString(), anyString(), anyLong(), anyString(), anyLong(), anyMap()))
                .thenReturn(RUN_NO);
        ChatStreamHandle handle = mock(ChatStreamHandle.class);
        when(handle.await(any(Duration.class))).thenReturn(true);
        when(pythonClient.streamChat(any(PythonChatRequest.class), any()))
                .thenAnswer(invocation -> {
                    Consumer<SseLine> consumer = invocation.getArgument(1);
                    consumer.accept(new SseLine("message", "{\"delta\":\"根据\"}"));
                    consumer.accept(new SseLine("done", "{\"modelName\":\"mock\",\"degraded\":true,"
                            + "\"content\":\"根据指南（降级替换）\"}"));
                    return handle;
                });
        when(messageWriter.appendAssistantMessage(eq(CONVERSATION_ID), anyString(), anyString(), anyString(),
                any(), any(), any(), anyString())).thenReturn(assistantMessage(103L));
        RecordingSink sink = new RecordingSink();

        service.process(conversation(), "VPN 连不上", null, user, TRACE_ID, sink, context());

        assertThat(sink.events).containsExactly("message", "done");
        ArgumentCaptor<String> contentCaptor = ArgumentCaptor.forClass(String.class);
        verify(messageWriter).appendAssistantMessage(eq(CONVERSATION_ID), contentCaptor.capture(),
                anyString(), eq("mock"), isNull(), isNull(), anyLong(), eq(TRACE_ID));
        assertThat(contentCaptor.getValue()).isEqualTo("根据指南（降级替换）");
    }

    @Test
    void upstreamErrorSendsErrorThenDoneWithoutSavingAssistantMessage() throws Exception {
        stubUserMessage();
        when(agentRunService.startRun(anyString(), anyString(), anyLong(), anyString(), anyLong(), anyMap()))
                .thenReturn(RUN_NO);
        ChatStreamHandle handle = mock(ChatStreamHandle.class);
        when(handle.await(any(Duration.class))).thenReturn(true);
        when(pythonClient.streamChat(any(PythonChatRequest.class), any()))
                .thenAnswer(invocation -> {
                    Consumer<SseLine> consumer = invocation.getArgument(1);
                    consumer.accept(new SseLine("message", "{\"delta\":\"根据\"}"));
                    consumer.accept(new SseLine("error", "{\"code\":50000,\"message\":\"模型超时\"}"));
                    return handle;
                });
        RecordingSink sink = new RecordingSink();

        service.process(conversation(), "VPN 连不上", null, user, TRACE_ID, sink, context());

        assertThat(sink.events).containsExactly("message", "error", "done");
        assertThat(sink.completed).isTrue();
        JsonNode error = objectMapper.readTree(sink.payloads.get(1));
        assertThat(error.path("code").asInt()).isEqualTo(ErrorCode.AI_UNAVAILABLE.getCode());
        JsonNode done = objectMapper.readTree(sink.payloads.get(2));
        assertThat(done.path("assistantMessageId").isNull()).isTrue();
        assertThat(done.path("runNo").asText()).isEqualTo(RUN_NO);
        verify(messageWriter, never()).appendAssistantMessage(any(), any(), any(), any(), any(), any(),
                any(), any());
        verify(agentRunService).completeRun(eq(RUN_NO), eq("FAILED"), anyMap(), anyString(), anyLong(),
                isNull());
    }

    @Test
    void upstreamConnectFailureSendsErrorThenDone() {
        stubUserMessage();
        when(agentRunService.startRun(anyString(), anyString(), anyLong(), anyString(), anyLong(), anyMap()))
                .thenReturn(RUN_NO);
        when(pythonClient.streamChat(any(PythonChatRequest.class), any()))
                .thenThrow(new BizException(ErrorCode.AI_UNAVAILABLE, "AI 服务响应超时"));
        RecordingSink sink = new RecordingSink();

        service.process(conversation(), "VPN 连不上", null, user, TRACE_ID, sink, context());

        assertThat(sink.events).containsExactly("error", "done");
        assertThat(sink.completed).isTrue();
        verify(agentRunService).completeRun(eq(RUN_NO), eq("FAILED"), anyMap(), anyString(), anyLong(),
                isNull());
    }

    @Test
    void clientDisconnectCancelsRunAndWritesNoAssistantMessage() throws Exception {
        stubUserMessage();
        when(agentRunService.startRun(anyString(), anyString(), anyLong(), anyString(), anyLong(), anyMap()))
                .thenReturn(RUN_NO);
        ChatStreamHandle handle = mock(ChatStreamHandle.class);
        when(handle.await(any(Duration.class))).thenReturn(true);
        when(pythonClient.streamChat(any(PythonChatRequest.class), any()))
                .thenAnswer(invocation -> {
                    Consumer<SseLine> consumer = invocation.getArgument(1);
                    consumer.accept(new SseLine("message", "{\"delta\":\"根据\"}"));
                    return handle;
                });
        RecordingSink sink = new RecordingSink();
        sink.failOnSend = true;

        service.process(conversation(), "VPN 连不上", null, user, TRACE_ID, sink, context());

        assertThat(sink.events).isEmpty();
        verify(handle, atLeastOnce()).close();
        verify(messageWriter, never()).appendAssistantMessage(any(), any(), any(), any(), any(), any(),
                any(), any());
        ArgumentCaptor<String> reasonCaptor = ArgumentCaptor.forClass(String.class);
        verify(agentRunService).completeRun(eq(RUN_NO), eq("CANCELED"), anyMap(), reasonCaptor.capture(),
                anyLong(), isNull());
        assertThat(reasonCaptor.getValue()).contains("客户端断开");
    }

    @Test
    void streamRejectsForeignConversationBeforeStartingWorker() {
        when(conversationService.getOwned(CONVERSATION_ID))
                .thenThrow(new BizException(ErrorCode.DATA_SCOPE_DENIED, "无权访问该会话"));
        SendMessageRequest request = new SendMessageRequest();
        request.setContent("VPN 连不上");

        BizException ex = catchThrowableOfType(() -> service.stream(CONVERSATION_ID, request),
                BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.DATA_SCOPE_DENIED);
    }

    private void stubUserMessage() {
        when(messageWriter.appendUserMessage(CONVERSATION_ID, "VPN 连不上"))
                .thenReturn(userMessage());
        when(messageWriter.recentHistory(CONVERSATION_ID, 10)).thenReturn(List.of(userMessage()));
    }

    private AiChatStreamServiceImpl.StreamContext context() {
        return new AiChatStreamServiceImpl.StreamContext(objectMapper);
    }

    private AiConversation conversation() {
        AiConversation conversation = new AiConversation();
        conversation.setId(CONVERSATION_ID);
        conversation.setUserId(USER_ID);
        conversation.setMode("AUTO");
        conversation.setMessageCount(0);
        conversation.setCreatedAt(LocalDateTime.now());
        return conversation;
    }

    private AiMessage userMessage() {
        AiMessage message = new AiMessage();
        message.setId(100L);
        message.setConversationId(CONVERSATION_ID);
        message.setRole("USER");
        message.setContent("VPN 连不上");
        return message;
    }

    private AiMessage assistantMessage(Long id) {
        AiMessage message = new AiMessage();
        message.setId(id);
        message.setConversationId(CONVERSATION_ID);
        message.setRole("ASSISTANT");
        message.setContent("根据指南");
        return message;
    }

    private static final class RecordingSink implements SseSink {

        private final List<String> events = new ArrayList<>();
        private final List<String> payloads = new ArrayList<>();
        private boolean completed;
        private boolean failOnSend;

        @Override
        public void send(String event, String data) throws IOException {
            if (failOnSend) {
                throw new IOException("客户端已断开");
            }
            events.add(event);
            payloads.add(data);
        }

        @Override
        public void complete() {
            completed = true;
        }
    }
}
