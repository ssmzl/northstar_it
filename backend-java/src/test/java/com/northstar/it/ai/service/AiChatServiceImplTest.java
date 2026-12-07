package com.northstar.it.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.agent.service.AgentRunService;
import com.northstar.it.ai.config.AiProperties;
import com.northstar.it.ai.dto.SendMessageRequest;
import com.northstar.it.ai.entity.AiConversation;
import com.northstar.it.ai.entity.AiMessage;
import com.northstar.it.ai.vo.SendMessageVO;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.integration.PythonClient;
import com.northstar.it.common.integration.dto.PythonChatRequest;
import com.northstar.it.common.integration.dto.PythonChatResponse;
import com.northstar.it.common.integration.dto.PythonChatStep;
import com.northstar.it.common.integration.dto.PythonCitation;
import com.northstar.it.common.integration.dto.PythonTokenUsage;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.service.TicketService;
import java.time.LocalDateTime;
import java.util.List;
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
class AiChatServiceImplTest {

    private static final Long USER_ID = 10L;
    private static final Long CONVERSATION_ID = 7L;
    private static final String RUN_NO = "RUN-20261207-0001";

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

    private AiChatServiceImpl service;
    private AiProperties aiProperties;

    @BeforeEach
    void setUp() {
        aiProperties = new AiProperties();
        aiProperties.setHistoryLimit(10);
        AiChatSupport chatSupport = new AiChatSupport(agentRunService);
        service = new AiChatServiceImpl(conversationService, messageWriter, rateLimiter, chatSupport,
                pythonClient, aiProperties, new ObjectMapper(), ticketService);
        LoginUser user = new LoginUser();
        user.setUserId(USER_ID);
        user.setRealName("张三");
        user.setDepartmentName("IT 部");
        user.setRoleCodes(List.of("EMPLOYEE"));
        SecurityContextHolder.getContext()
                .setAuthentication(new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void successSavesBothMessagesAndCompletesRun() {
        when(conversationService.getOwned(CONVERSATION_ID))
                .thenReturn(conversation(CONVERSATION_ID, USER_ID, "AUTO", null));
        when(messageWriter.appendUserMessage(CONVERSATION_ID, "VPN 连不上")).thenReturn(message(100L, "USER"));
        when(messageWriter.recentHistory(CONVERSATION_ID, 10)).thenReturn(List.of(message(100L, "USER")));
        when(agentRunService.startRun(eq("it_chat"), eq("USER"), eq(USER_ID), eq("CONVERSATION"),
                eq(CONVERSATION_ID), anyMap())).thenReturn(RUN_NO);
        PythonChatResponse response = new PythonChatResponse("建议先检查客户端版本",
                List.of(new PythonCitation(21L, "VPN 指南", 3, 0.82)), "mock", 1200L, false,
                new PythonTokenUsage(11, 22),
                List.of(new PythonChatStep("answer", "LLM", 1, "SUCCESS", 900L, 33)));
        when(pythonClient.chat(any(PythonChatRequest.class))).thenReturn(response);
        when(messageWriter.appendAssistantMessage(eq(CONVERSATION_ID), anyString(), anyString(), anyString(),
                any(), any(), any(), anyString())).thenReturn(message(101L, "ASSISTANT"));
        when(ticketService.getVisibleTicket(55L)).thenReturn(new SysTicket());

        SendMessageVO result = service.sendMessage(CONVERSATION_ID, request("VPN 连不上", 55L));

        assertThat(result.userMessageId()).isEqualTo(100L);
        assertThat(result.assistantMessageId()).isEqualTo(101L);
        assertThat(result.content()).isEqualTo("建议先检查客户端版本");
        assertThat(result.citations()).hasSize(1);
        assertThat(result.runNo()).isEqualTo(RUN_NO);
        assertThat(result.degraded()).isFalse();

        ArgumentCaptor<PythonChatRequest> payloadCaptor = ArgumentCaptor.forClass(PythonChatRequest.class);
        verify(pythonClient).chat(payloadCaptor.capture());
        PythonChatRequest payload = payloadCaptor.getValue();
        assertThat(payload.conversationId()).isEqualTo(CONVERSATION_ID);
        assertThat(payload.ticketId()).isEqualTo(55L);
        assertThat(payload.mode()).isEqualTo("TICKET_ASSIST");
        assertThat(payload.runNo()).isEqualTo(RUN_NO);
        assertThat(payload.messages()).hasSize(1);
        assertThat(payload.userContext().userId()).isEqualTo(USER_ID);

        verify(agentRunService).completeRun(eq(RUN_NO), eq("SUCCESS"), anyMap(), isNull(), eq(1200L),
                any());
        verify(messageWriter).updateConversationStats(any(AiConversation.class), eq("VPN 连不上"), eq(2));
    }

    @Test
    void pythonFailureKeepsUserMessageAndThrowsAiUnavailable() {
        when(conversationService.getOwned(CONVERSATION_ID))
                .thenReturn(conversation(CONVERSATION_ID, USER_ID, "AUTO", null));
        when(messageWriter.appendUserMessage(CONVERSATION_ID, "VPN 连不上")).thenReturn(message(100L, "USER"));
        when(messageWriter.recentHistory(CONVERSATION_ID, 10)).thenReturn(List.of(message(100L, "USER")));
        when(agentRunService.startRun(anyString(), anyString(), anyLong(), anyString(), anyLong(), anyMap()))
                .thenReturn(RUN_NO);
        when(pythonClient.chat(any(PythonChatRequest.class)))
                .thenThrow(new BizException(ErrorCode.AI_UNAVAILABLE, "AI 服务调用失败"));

        BizException ex = catchThrowableOfType(
                () -> service.sendMessage(CONVERSATION_ID, request("VPN 连不上", null)), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.AI_UNAVAILABLE);
        verify(messageWriter).appendUserMessage(CONVERSATION_ID, "VPN 连不上");
        verify(messageWriter, never()).appendAssistantMessage(any(), any(), any(), any(), any(), any(),
                any(), any());
        verify(messageWriter, never()).updateConversationStats(any(), any(), anyInt());
        verify(agentRunService).completeRun(eq(RUN_NO), eq("FAILED"), anyMap(), anyString(), anyLong(),
                isNull());
    }

    @Test
    void rateLimitExceededStopsBeforeSavingMessage() {
        when(conversationService.getOwned(CONVERSATION_ID))
                .thenReturn(conversation(CONVERSATION_ID, USER_ID, "AUTO", null));
        doThrow(new BizException(ErrorCode.TOO_MANY_REQUESTS, "AI 请求过于频繁"))
                .when(rateLimiter).check(USER_ID);

        BizException ex = catchThrowableOfType(
                () -> service.sendMessage(CONVERSATION_ID, request("VPN 连不上", null)), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.TOO_MANY_REQUESTS);
        verify(messageWriter, never()).appendUserMessage(any(), any());
        verify(pythonClient, never()).chat(any());
    }

    @Test
    void conversationOfAnotherUserIsRejected() {
        when(conversationService.getOwned(CONVERSATION_ID))
                .thenThrow(new BizException(ErrorCode.DATA_SCOPE_DENIED, "无权访问该会话"));

        BizException ex = catchThrowableOfType(
                () -> service.sendMessage(CONVERSATION_ID, request("VPN 连不上", null)), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.DATA_SCOPE_DENIED);
        verify(messageWriter, never()).appendUserMessage(any(), any());
    }

    private SendMessageRequest request(String content, Long ticketId) {
        SendMessageRequest request = new SendMessageRequest();
        request.setContent(content);
        request.setTicketId(ticketId);
        return request;
    }

    private AiConversation conversation(Long id, Long userId, String mode, String title) {
        AiConversation conversation = new AiConversation();
        conversation.setId(id);
        conversation.setUserId(userId);
        conversation.setMode(mode);
        conversation.setTitle(title);
        conversation.setMessageCount(0);
        conversation.setCreatedAt(LocalDateTime.now());
        return conversation;
    }

    private AiMessage message(Long id, String role) {
        AiMessage message = new AiMessage();
        message.setId(id);
        message.setConversationId(CONVERSATION_ID);
        message.setRole(role);
        message.setContent("VPN 连不上");
        message.setCreatedAt(LocalDateTime.now());
        return message;
    }
}
