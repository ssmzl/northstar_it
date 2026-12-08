package com.northstar.it.notification.mq;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.notification.service.DeadLetterMessageService;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.messaging.handler.annotation.Payload;
import org.springframework.stereotype.Component;

/**
 * 死信消费者：把死信消息落库，供管理端查看与重放，不修改任何业务数据。
 *
 * <p>注意：这里不能向外抛异常。死信队列本身没有下一级死信交换机，
 * 抛异常会触发容器重试并重新投递回同一队列，形成无限循环。
 */
@Component
public class DeadLetterConsumer {

    private static final Logger log = LoggerFactory.getLogger(DeadLetterConsumer.class);

    private static final String HEADER_ORIGINAL_EXCHANGE = "x-original-exchange";
    private static final String HEADER_ORIGINAL_ROUTING_KEY = "x-original-routingKey";
    private static final String HEADER_FIRST_DEATH_EXCHANGE = "x-first-death-exchange";
    private static final String HEADER_FIRST_DEATH_ROUTING_KEY = "x-first-death-routing-key";
    private static final String HEADER_EXCEPTION_MESSAGE = "x-exception-message";
    private static final String HEADER_FIRST_DEATH_REASON = "x-first-death-reason";

    private final DeadLetterMessageService deadLetterMessageService;
    private final ObjectMapper objectMapper;

    public DeadLetterConsumer(DeadLetterMessageService deadLetterMessageService, ObjectMapper objectMapper) {
        this.deadLetterMessageService = deadLetterMessageService;
        this.objectMapper = objectMapper;
    }

    @RabbitListener(queues = RabbitMqConfig.DEAD_QUEUE)
    public void onDeadLetter(@Payload Message message) {
        MessageProperties properties = message.getMessageProperties();
        // RepublishMessageRecoverer 会把原始交换机与路由键透传到 x-original-*，优先使用
        String exchange = firstText(header(properties, HEADER_ORIGINAL_EXCHANGE),
                header(properties, HEADER_FIRST_DEATH_EXCHANGE));
        String routingKey = firstText(header(properties, HEADER_ORIGINAL_ROUTING_KEY),
                header(properties, HEADER_FIRST_DEATH_ROUTING_KEY));
        String failReason = firstText(header(properties, HEADER_EXCEPTION_MESSAGE),
                header(properties, HEADER_FIRST_DEATH_REASON));
        String payload = new String(message.getBody(), StandardCharsets.UTF_8);

        String messageId = readEnvelopeField(payload, "messageId");
        String eventType = readEnvelopeField(payload, "eventType");

        log.error("收到死信消息 routingKey={} exchange={} messageId={} eventType={} reason={}",
                routingKey, exchange, messageId, eventType, failReason);
        try {
            deadLetterMessageService.recordDeadLetter(messageId, eventType, exchange, routingKey,
                    payload, failReason);
        } catch (RuntimeException ex) {
            // 落库失败只能记录日志，不能抛出，否则消息会无限循环回到死信队列
            log.error("死信消息落库失败，请人工排查 routingKey={} messageId={} payload={}",
                    routingKey, messageId, payload, ex);
        }
    }

    private String header(MessageProperties properties, String name) {
        Object value = properties.getHeader(name);
        if (value == null) {
            return null;
        }
        if (value instanceof byte[] bytes) {
            return new String(bytes, StandardCharsets.UTF_8);
        }
        return String.valueOf(value);
    }

    private String firstText(String first, String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        return second == null || second.isBlank() ? null : second;
    }

    /**
     * 报文可能不是标准事件信封（例如第三方投递），解析失败时返回 null 而不是中断处理。
     */
    private String readEnvelopeField(String payload, String field) {
        if (payload == null || payload.isBlank()) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(payload);
            JsonNode value = node == null ? null : node.get(field);
            return value == null || value.isNull() ? null : value.asText();
        } catch (Exception ex) {
            log.warn("死信报文不是合法 JSON，无法解析字段 {}", field);
            return null;
        }
    }
}
