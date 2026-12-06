package com.northstar.it.notification.mq;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

/**
 * 死信消费者：只记录日志与原始路由键，供排查与后续人工重放，不修改业务数据。
 */
@Component
public class DeadLetterConsumer {

    private static final Logger log = LoggerFactory.getLogger(DeadLetterConsumer.class);

    @RabbitListener(queues = RabbitMqConfig.DEAD_QUEUE)
    public void onDeadLetter(@Payload Message message,
            @Header(name = "x-first-death-reason", required = false) String reason,
            @Header(name = "x-exception-message", required = false) String exceptionMessage) {
        log.error("收到死信消息 routingKey={} reason={} exception={}",
                message.getMessageProperties().getReceivedRoutingKey(), reason, exceptionMessage);
    }
}
