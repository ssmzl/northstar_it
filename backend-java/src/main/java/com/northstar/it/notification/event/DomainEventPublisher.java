package com.northstar.it.notification.event;

/**
 * 领域事件发布入口：实现方负责在事务提交后发送，发送失败不影响业务事务。
 */
public interface DomainEventPublisher {

    void publishAfterCommit(EventEnvelope event);
}
