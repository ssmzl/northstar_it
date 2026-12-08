package com.northstar.it.notification.service;

import com.northstar.it.common.api.PageResult;
import com.northstar.it.notification.dto.DeadLetterQuery;
import com.northstar.it.notification.vo.DeadLetterMessageVO;

/**
 * 死信消息管理：消费端落库、管理端查询与重放。
 */
public interface DeadLetterMessageService {

    /**
     * 消费端调用：把进入死信队列的原始报文落库，保留 messageId、路由键与失败原因。
     */
    void recordDeadLetter(String messageId, String eventType, String originalExchange,
            String routingKey, String payload, String exceptionMessage);

    PageResult<DeadLetterMessageVO> page(DeadLetterQuery query);

    /**
     * 重放：把原始报文按原路由键重新投递到业务交换机。只允许对 PENDING / FAILED 状态重放。
     */
    DeadLetterMessageVO replay(Long id);

    /**
     * 忽略：标记为人工确认无需重放，保留记录便于追溯。
     */
    DeadLetterMessageVO ignore(Long id);
}
