package com.northstar.it.notification.mq;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.MessageListener;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.SimpleMessageListenerContainer;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;
import org.springframework.amqp.rabbit.retry.RepublishMessageRecoverer;
import org.springframework.amqp.support.converter.DefaultJackson2JavaTypeMapper;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
/**
 * RabbitMQ 拓扑：业务 topic 交换机、三个业务队列、死信交换机与死信队列。
 * 队列持久化，消费失败由容器重试，超过上限后由 RepublishMessageRecoverer 转入死信。
 */
@Configuration
public class RabbitMqConfig {

    private static final Logger log = LoggerFactory.getLogger(RabbitMqConfig.class);

    public static final String EXCHANGE = "northstar.topic";
    public static final String DEAD_LETTER_EXCHANGE = "northstar.dlx";
    public static final String DEAD_LETTER_ROUTING_KEY = "dead";

    public static final String TICKET_CREATED_QUEUE = "northstar.ticket.created.q";
    public static final String TICKET_NOTIFY_QUEUE = "northstar.ticket.notify.q";
    public static final String KNOWLEDGE_INDEX_QUEUE = "northstar.knowledge.index.q";
    public static final String TICKET_AI_QUEUE = "northstar.ticket.ai.q";
    public static final String DEAD_QUEUE = "northstar.dead.q";

    @Bean
    public TopicExchange northstarTopicExchange() {
        return new TopicExchange(EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange northstarDeadLetterExchange() {
        return new DirectExchange(DEAD_LETTER_EXCHANGE, true, false);
    }

    private Queue durableQueue(String name) {
        return QueueBuilder.durable(name)
                .deadLetterExchange(DEAD_LETTER_EXCHANGE)
                .deadLetterRoutingKey(DEAD_LETTER_ROUTING_KEY)
                .build();
    }

    @Bean
    public Queue ticketCreatedQueue() {
        return durableQueue(TICKET_CREATED_QUEUE);
    }

    @Bean
    public Queue ticketNotifyQueue() {
        return durableQueue(TICKET_NOTIFY_QUEUE);
    }

    @Bean
    public Queue knowledgeIndexQueue() {
        return durableQueue(KNOWLEDGE_INDEX_QUEUE);
    }

    /**
     * 工单 AI 分析队列：工单创建后自动预生成建议，以及手动触发分析。
     */
    @Bean
    public Queue ticketAiQueue() {
        return durableQueue(TICKET_AI_QUEUE);
    }

    @Bean
    public Queue deadLetterQueue() {
        return QueueBuilder.durable(DEAD_QUEUE).build();
    }

    /**
     * 死信队列专用监听容器：用原生 {@link MessageListener} 直接读取原始报文，
     * 不经过 Jackson 转换（死信报文可能不是合法 JSON），也不参与全局重试，
     * 从根上避免“死信消费失败 → 再投死信”的无限循环。
     */
    @Bean
    public SimpleMessageListenerContainer deadLetterListenerContainer(ConnectionFactory connectionFactory,
            DeadLetterConsumer deadLetterConsumer) {
        SimpleMessageListenerContainer container = new SimpleMessageListenerContainer(connectionFactory);
        container.setQueueNames(DEAD_QUEUE);
        container.setMessageListener((MessageListener) deadLetterConsumer::onDeadLetter);
        return container;
    }

    @Bean
    public Binding ticketCreatedBinding(Queue ticketCreatedQueue, TopicExchange northstarTopicExchange) {
        return BindingBuilder.bind(ticketCreatedQueue).to(northstarTopicExchange).with("ticket.created");
    }

    @Bean
    public Binding ticketNotifyAssignedBinding(Queue ticketNotifyQueue, TopicExchange northstarTopicExchange) {
        return BindingBuilder.bind(ticketNotifyQueue).to(northstarTopicExchange).with("ticket.assigned");
    }

    @Bean
    public Binding ticketNotifyStatusBinding(Queue ticketNotifyQueue, TopicExchange northstarTopicExchange) {
        return BindingBuilder.bind(ticketNotifyQueue).to(northstarTopicExchange).with("ticket.status.changed");
    }

    @Bean
    public Binding knowledgeIndexBinding(Queue knowledgeIndexQueue, TopicExchange northstarTopicExchange) {
        return BindingBuilder.bind(knowledgeIndexQueue).to(northstarTopicExchange).with("knowledge.document.*");
    }

    @Bean
    public Binding ticketAiCreatedBinding(Queue ticketAiQueue, TopicExchange northstarTopicExchange) {
        return BindingBuilder.bind(ticketAiQueue).to(northstarTopicExchange).with("ticket.created");
    }

    @Bean
    public Binding ticketAiRequestedBinding(Queue ticketAiQueue, TopicExchange northstarTopicExchange) {
        return BindingBuilder.bind(ticketAiQueue).to(northstarTopicExchange).with("ticket.ai.requested");
    }

    @Bean
    public Binding deadLetterBinding(Queue deadLetterQueue, DirectExchange northstarDeadLetterExchange) {
        return BindingBuilder.bind(deadLetterQueue).to(northstarDeadLetterExchange)
                .with(DEAD_LETTER_ROUTING_KEY);
    }

    @Bean
    public MessageConverter messageConverter() {
        Jackson2JsonMessageConverter converter = new Jackson2JsonMessageConverter();
        // 只信任本项目与 JDK 基础类型，避免按消息头反序列化任意类。
        // 项目类必须用通配符写法：信任项按“完整类名或 xxx.* 前缀”匹配，
        // 只写 com.northstar.it 不会覆盖 com.northstar.it.** 下的类（死信报文带 __TypeId__ 头）。
        DefaultJackson2JavaTypeMapper typeMapper = new DefaultJackson2JavaTypeMapper();
        typeMapper.setTrustedPackages("com.northstar.it.*", "java.util", "java.lang");
        converter.setJavaTypeMapper(typeMapper);
        return converter;
    }

    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory connectionFactory, MessageConverter messageConverter) {
        RabbitTemplate template = new RabbitTemplate(connectionFactory);
        template.setMessageConverter(messageConverter);
        template.setMandatory(true);
        return template;
    }

    /**
     * 监听器重试耗尽后把消息转发到死信交换机，保留原始消息体与异常信息。
     *
     * <p>死信队列自身消费失败时不再转发：死信队列没有下一级死信交换机，
     * 再次转发会让同一条消息在 dead.q → dlx → dead.q 之间无限循环。
     */
    @Bean
    public MessageRecoverer messageRecoverer(RabbitTemplate rabbitTemplate) {
        RepublishMessageRecoverer republish =
                new RepublishMessageRecoverer(rabbitTemplate, DEAD_LETTER_EXCHANGE, DEAD_LETTER_ROUTING_KEY);
        return (message, cause) -> {
            String queue = message.getMessageProperties().getConsumerQueue();
            if (DEAD_QUEUE.equals(queue)) {
                log.error("死信队列消费失败，跳过再次转发以避免无限重投 messageId={}",
                        message.getMessageProperties().getMessageId(), cause);
                return;
            }
            log.error("消息重试耗尽，转入死信 queue={} messageId={}", queue,
                    message.getMessageProperties().getMessageId(), cause);
            republish.recover(message, cause);
        };
    }
}
