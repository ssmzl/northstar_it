package com.northstar.it.ai.mq;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.northstar.it.ai.config.AiProperties;
import com.northstar.it.ai.entity.AiTask;
import com.northstar.it.ai.event.AiEvents;
import com.northstar.it.ai.service.AiTaskService;
import com.northstar.it.ai.service.TicketAiService;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.notification.event.EventEnvelope;
import com.northstar.it.notification.mq.MqConsumeLogService;
import com.northstar.it.ticket.event.TicketEvents;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TicketAiConsumerTest {

    private static final String GROUP = TicketAiConsumer.CONSUMER_GROUP;
    private static final Long TICKET_ID = 31L;

    @Mock
    private MqConsumeLogService consumeLogService;
    @Mock
    private AiTaskService taskService;
    @Mock
    private TicketAiService ticketAiService;

    private AiProperties aiProperties;
    private TicketAiConsumer consumer;

    @BeforeEach
    void setUp() {
        aiProperties = new AiProperties();
        aiProperties.setAutoTriageEnabled(true);
        consumer = new TicketAiConsumer(consumeLogService, taskService, ticketAiService, aiProperties);
    }

    @Test
    void ticketCreatedTriggersAutoTriage() {
        when(consumeLogService.tryStart(anyString(), eq(GROUP), anyString())).thenReturn(true);
        when(ticketAiService.findRecentUnadoptedClassifyTaskId(TICKET_ID)).thenReturn(null);
        AiTask task = task(51L, "PENDING");
        when(taskService.createTicketTriageTask(eq(TICKET_ID), anyMap())).thenReturn(task);
        EventEnvelope event = createdEvent();

        consumer.onTicketAiEvent(event);

        verify(ticketAiService).executeTriage(task);
        verify(consumeLogService).markSuccess(event.getMessageId(), GROUP);
    }

    @Test
    void autoTriageDisabledSkipsTaskCreation() {
        aiProperties.setAutoTriageEnabled(false);
        when(consumeLogService.tryStart(anyString(), eq(GROUP), anyString())).thenReturn(true);
        EventEnvelope event = createdEvent();

        consumer.onTicketAiEvent(event);

        verifyNoInteractions(taskService);
        verifyNoInteractions(ticketAiService);
        verify(consumeLogService).markSuccess(event.getMessageId(), GROUP);
    }

    @Test
    void existingUnadoptedSuggestionSkipsAutoTriage() {
        when(consumeLogService.tryStart(anyString(), eq(GROUP), anyString())).thenReturn(true);
        when(ticketAiService.findRecentUnadoptedClassifyTaskId(TICKET_ID)).thenReturn(88L);
        EventEnvelope event = createdEvent();

        consumer.onTicketAiEvent(event);

        verify(taskService, never()).createTicketTriageTask(any(), anyMap());
        verify(ticketAiService, never()).executeTriage(any());
        verify(consumeLogService).markSuccess(event.getMessageId(), GROUP);
    }

    @Test
    void duplicateMessageIsSkipped() {
        when(consumeLogService.tryStart(anyString(), eq(GROUP), anyString())).thenReturn(false);

        consumer.onTicketAiEvent(createdEvent());

        verifyNoInteractions(taskService);
        verifyNoInteractions(ticketAiService);
        verify(consumeLogService, never()).markSuccess(anyString(), anyString());
    }

    @Test
    void requestedEventExecutesPendingTask() {
        when(consumeLogService.tryStart(anyString(), eq(GROUP), anyString())).thenReturn(true);
        AiTask task = task(52L, "PENDING");
        when(taskService.findById(52L)).thenReturn(task);
        when(ticketAiService.findRecentUnadoptedClassifyTaskId(TICKET_ID)).thenReturn(null);
        EventEnvelope event = requestedEvent(52L);

        consumer.onTicketAiEvent(event);

        verify(ticketAiService).executeTriage(task);
        verify(consumeLogService).markSuccess(event.getMessageId(), GROUP);
    }

    @Test
    void requestedEventSkipsFinishedTask() {
        when(consumeLogService.tryStart(anyString(), eq(GROUP), anyString())).thenReturn(true);
        when(taskService.findById(52L)).thenReturn(task(52L, "SUCCESS"));
        EventEnvelope event = requestedEvent(52L);

        consumer.onTicketAiEvent(event);

        verify(ticketAiService, never()).executeTriage(any());
        verify(ticketAiService, never()).findRecentUnadoptedClassifyTaskId(any());
        verify(consumeLogService).markSuccess(event.getMessageId(), GROUP);
    }

    @Test
    void requestedEventSkipsWhenSuggestionAlreadyGenerated() {
        when(consumeLogService.tryStart(anyString(), eq(GROUP), anyString())).thenReturn(true);
        AiTask task = task(53L, "FAILED");
        when(taskService.findById(53L)).thenReturn(task);
        when(ticketAiService.findRecentUnadoptedClassifyTaskId(TICKET_ID)).thenReturn(91L);
        EventEnvelope event = requestedEvent(53L);

        consumer.onTicketAiEvent(event);

        verify(ticketAiService, never()).executeTriage(any());
        verify(consumeLogService).markSuccess(event.getMessageId(), GROUP);
    }

    @Test
    void dependencyFailureIsRethrownForRetry() {
        when(consumeLogService.tryStart(anyString(), eq(GROUP), anyString())).thenReturn(true);
        AiTask task = task(54L, "PENDING");
        when(taskService.findById(54L)).thenReturn(task);
        when(ticketAiService.findRecentUnadoptedClassifyTaskId(TICKET_ID)).thenReturn(null);
        doThrow(new BizException(ErrorCode.AI_UNAVAILABLE, "AI 服务暂不可用"))
                .when(ticketAiService).executeTriage(task);
        EventEnvelope event = requestedEvent(54L);

        assertThatThrownBy(() -> consumer.onTicketAiEvent(event)).isInstanceOf(BizException.class);

        verify(consumeLogService).markFailed(eq(event.getMessageId()), eq(GROUP), anyString());
        verify(consumeLogService, never()).markSuccess(anyString(), anyString());
    }

    @Test
    void businessFailureIsSwallowedAfterTaskMarkedFailed() {
        when(consumeLogService.tryStart(anyString(), eq(GROUP), anyString())).thenReturn(true);
        AiTask task = task(55L, "PENDING");
        when(taskService.findById(55L)).thenReturn(task);
        when(ticketAiService.findRecentUnadoptedClassifyTaskId(TICKET_ID)).thenReturn(null);
        doThrow(new BizException(ErrorCode.BUSINESS_RULE_VIOLATION, "建议已存在"))
                .when(ticketAiService).executeTriage(task);
        EventEnvelope event = requestedEvent(55L);

        consumer.onTicketAiEvent(event);

        verify(consumeLogService).markSuccess(event.getMessageId(), GROUP);
        verify(consumeLogService, never()).markFailed(anyString(), anyString(), anyString());
    }

    private EventEnvelope createdEvent() {
        return EventEnvelope.of(TicketEvents.TICKET_CREATED,
                Map.of("ticketId", TICKET_ID, "ticketNo", "INC-202612-0001", "applicantId", 31));
    }

    private EventEnvelope requestedEvent(Long taskId) {
        return EventEnvelope.of(AiEvents.TICKET_AI_REQUESTED,
                Map.of("taskId", taskId, "ticketId", TICKET_ID));
    }

    private AiTask task(Long id, String status) {
        AiTask task = new AiTask();
        task.setId(id);
        task.setTaskNo("TASK-20261207-0000" + id);
        task.setBizId(TICKET_ID);
        task.setStatus(status);
        return task;
    }
}
