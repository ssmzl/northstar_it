package com.northstar.it.ai.mq;

import com.northstar.it.ai.config.AiProperties;
import com.northstar.it.ai.entity.AiTask;
import com.northstar.it.ai.enums.AiTaskStatus;
import com.northstar.it.ai.event.AiEvents;
import com.northstar.it.ai.service.AiTaskService;
import com.northstar.it.ai.service.TicketAiService;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.notification.event.EventEnvelope;
import com.northstar.it.notification.mq.MqConsumeLogService;
import com.northstar.it.notification.mq.RabbitMqConfig;
import com.northstar.it.ticket.event.TicketEvents;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * 工单 AI 分析消费者：{@code ticket.created} 自动预生成、{@code ticket.ai.requested} 手动触发。
 *
 * <p>异常策略：AI 依赖不可用属于基础设施异常，抛出交给容器重试并在失败后进入死信；
 * 业务失败（工单已删除、建议已存在等）只记录并视为已处理，避免无意义重试影响工单主流程。</p>
 */
@Component
public class TicketAiConsumer {

    private static final Logger log = LoggerFactory.getLogger(TicketAiConsumer.class);

    static final String CONSUMER_GROUP = "northstar-ai-triage";

    private final MqConsumeLogService consumeLogService;
    private final AiTaskService taskService;
    private final TicketAiService ticketAiService;
    private final AiProperties aiProperties;

    public TicketAiConsumer(MqConsumeLogService consumeLogService, AiTaskService taskService,
            TicketAiService ticketAiService, AiProperties aiProperties) {
        this.consumeLogService = consumeLogService;
        this.taskService = taskService;
        this.ticketAiService = ticketAiService;
        this.aiProperties = aiProperties;
    }

    @RabbitListener(queues = RabbitMqConfig.TICKET_AI_QUEUE)
    public void onTicketAiEvent(EventEnvelope event) {
        String eventType = event.getEventType();
        if (!consumeLogService.tryStart(event.getMessageId(), CONSUMER_GROUP, eventType)) {
            log.debug("跳过重复 AI 事件 messageId={} eventType={}", event.getMessageId(), eventType);
            return;
        }
        try {
            dispatch(event);
            consumeLogService.markSuccess(event.getMessageId(), CONSUMER_GROUP);
        } catch (RuntimeException ex) {
            int retryCount = consumeLogService.markFailed(event.getMessageId(), CONSUMER_GROUP,
                    ex.getMessage());
            log.error("AI 事件处理失败 messageId={} eventType={} retry={}", event.getMessageId(), eventType,
                    retryCount, ex);
            throw ex;
        }
    }

    private void dispatch(EventEnvelope event) {
        String eventType = event.getEventType() == null ? "" : event.getEventType();
        switch (eventType) {
            case TicketEvents.TICKET_CREATED -> handleTicketCreated(event);
            case AiEvents.TICKET_AI_REQUESTED -> handleAiRequested(event);
            default -> log.debug("忽略无关 AI 事件 eventType={}", eventType);
        }
    }

    private void handleTicketCreated(EventEnvelope event) {
        if (!aiProperties.isAutoTriageEnabled()) {
            log.debug("自动预生成已关闭，跳过 ticketId={}", longValue(event.getPayload(), "ticketId"));
            return;
        }
        Long ticketId = longValue(event.getPayload(), "ticketId");
        if (ticketId == null) {
            log.warn("ticket.created 缺少 ticketId，跳过 messageId={}", event.getMessageId());
            return;
        }
        if (ticketAiService.findRecentUnadoptedClassifyTaskId(ticketId) != null) {
            log.info("工单已有 1 小时内未采纳的 AI 建议，跳过自动预生成 ticketId={}", ticketId);
            return;
        }
        AiTask task = taskService.createTicketTriageTask(ticketId, requestPayload(ticketId, "TICKET_CREATED"));
        executeTask(task);
    }

    private void handleAiRequested(EventEnvelope event) {
        Long taskId = longValue(event.getPayload(), "taskId");
        if (taskId == null) {
            log.warn("ticket.ai.requested 缺少 taskId，跳过 messageId={}", event.getMessageId());
            return;
        }
        AiTask task = taskService.findById(taskId);
        if (task == null) {
            log.info("AI 任务不存在，跳过 taskId={}", taskId);
            return;
        }
        if (!AiTaskStatus.executable(task.getStatus())) {
            log.info("AI 任务状态不可执行，跳过 taskId={} status={}", taskId, task.getStatus());
            return;
        }
        if (ticketAiService.findRecentUnadoptedClassifyTaskId(task.getBizId()) != null) {
            log.info("工单已有未采纳的 AI 建议，跳过重复生成 taskId={} ticketId={}", taskId, task.getBizId());
            return;
        }
        executeTask(task);
    }

    /**
     * 依赖异常向上抛出触发重试/死信；业务异常已由任务状态记录，视为消息处理完成。
     */
    private void executeTask(AiTask task) {
        try {
            ticketAiService.executeTriage(task);
        } catch (BizException ex) {
            if (isDependencyFailure(ex)) {
                throw ex;
            }
            log.warn("工单 AI 分析未完成，按业务失败处理 taskId={} message={}", task.getId(), ex.getMessage());
        }
    }

    private static boolean isDependencyFailure(BizException ex) {
        return ex.getErrorCode() == ErrorCode.AI_UNAVAILABLE
                || ex.getErrorCode() == ErrorCode.DEPENDENCY_UNAVAILABLE;
    }

    private static Map<String, Object> requestPayload(Long ticketId, String source) {
        return Map.of("ticketId", ticketId, "source", source);
    }

    private static Long longValue(Map<String, Object> payload, String key) {
        Object value = payload == null ? null : payload.get(key);
        return value instanceof Number number ? number.longValue() : null;
    }
}
