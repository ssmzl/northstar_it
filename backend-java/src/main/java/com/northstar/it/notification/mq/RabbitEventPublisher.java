package com.northstar.it.notification.mq;

import com.northstar.it.notification.event.DomainEventPublisher;
import com.northstar.it.notification.event.EventEnvelope;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * 事件发布：只允许在事务提交后发送；发送失败只记录日志，不回滚业务事务。
 */
@Component
public class RabbitEventPublisher implements DomainEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(RabbitEventPublisher.class);

    private final RabbitTemplate rabbitTemplate;

    public RabbitEventPublisher(RabbitTemplate rabbitTemplate) {
        this.rabbitTemplate = rabbitTemplate;
    }

    @Override
    public void publishAfterCommit(EventEnvelope event) {
        Runnable task = () -> send(event);
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    task.run();
                }
            });
        } else {
            task.run();
        }
    }

    private void send(EventEnvelope event) {
        try {
            CorrelationData correlationData = new CorrelationData(event.getMessageId());
            rabbitTemplate.convertAndSend(RabbitMqConfig.EXCHANGE, event.getEventType(), event, correlationData);
            correlationData.getFuture().whenComplete((confirm, ex) -> {
                if (ex != null || confirm == null || !confirm.isAck()) {
                    log.error("消息发送未确认 eventType={} messageId={}", event.getEventType(), event.getMessageId(), ex);
                }
            });
        } catch (Exception ex) {
            log.error("消息发送失败 eventType={} messageId={}", event.getEventType(), event.getMessageId(), ex);
        }
    }
}
