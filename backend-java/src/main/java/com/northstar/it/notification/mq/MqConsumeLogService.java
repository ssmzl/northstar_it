package com.northstar.it.notification.mq;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.northstar.it.notification.entity.SysMqConsumeLog;
import com.northstar.it.notification.mapper.SysMqConsumeLogMapper;
import java.time.Duration;
import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * 消费幂等：{@code (message_id, consumer_group)} 唯一。
 * SUCCESS 直接跳过；PROCESSING 5 分钟内视为重复投递；FAILED 或超时的 PROCESSING 允许重新执行。
 */
@Service
public class MqConsumeLogService {

    private static final Logger log = LoggerFactory.getLogger(MqConsumeLogService.class);

    private static final Duration PROCESSING_TIMEOUT = Duration.ofMinutes(5);
    private static final int MAX_RETRY = 3;

    private final SysMqConsumeLogMapper consumeLogMapper;

    public MqConsumeLogService(SysMqConsumeLogMapper consumeLogMapper) {
        this.consumeLogMapper = consumeLogMapper;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean tryStart(String messageId, String consumerGroup, String eventType) {
        if (messageId == null || messageId.isBlank()) {
            return true;
        }
        SysMqConsumeLog existing = find(messageId, consumerGroup);
        if (existing == null) {
            SysMqConsumeLog record = new SysMqConsumeLog();
            record.setMessageId(messageId);
            record.setConsumerGroup(consumerGroup);
            record.setEventType(eventType);
            record.setStatus("PROCESSING");
            record.setRetryCount(0);
            try {
                consumeLogMapper.insert(record);
                return true;
            } catch (DuplicateKeyException ex) {
                log.info("并发重复投递，跳过 messageId={} group={}", messageId, consumerGroup);
                return false;
            }
        }
        if ("SUCCESS".equals(existing.getStatus())) {
            return false;
        }
        if ("PROCESSING".equals(existing.getStatus())) {
            LocalDateTime updatedAt = existing.getUpdatedAt() == null ? existing.getCreatedAt() : existing.getUpdatedAt();
            if (updatedAt != null && updatedAt.isAfter(LocalDateTime.now().minus(PROCESSING_TIMEOUT))) {
                return false;
            }
        }
        SysMqConsumeLog update = new SysMqConsumeLog();
        update.setId(existing.getId());
        update.setStatus("PROCESSING");
        update.setEventType(eventType);
        update.setRetryCount(existing.getRetryCount() == null ? 1 : existing.getRetryCount() + 1);
        consumeLogMapper.updateById(update);
        return true;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markSuccess(String messageId, String consumerGroup) {
        SysMqConsumeLog update = new SysMqConsumeLog();
        update.setStatus("SUCCESS");
        update.setErrorMessage(null);
        consumeLogMapper.update(update, Wrappers.<SysMqConsumeLog>lambdaUpdate()
                .eq(SysMqConsumeLog::getMessageId, messageId)
                .eq(SysMqConsumeLog::getConsumerGroup, consumerGroup));
    }

    /**
     * 记录失败；达到重试上限时标记 DEAD，随后由容器把消息转入死信队列。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int markFailed(String messageId, String consumerGroup, String errorMessage) {
        SysMqConsumeLog existing = find(messageId, consumerGroup);
        int retryCount = existing == null || existing.getRetryCount() == null ? 1 : existing.getRetryCount() + 1;
        SysMqConsumeLog update = new SysMqConsumeLog();
        update.setStatus(retryCount >= MAX_RETRY ? "DEAD" : "FAILED");
        update.setRetryCount(retryCount);
        update.setErrorMessage(errorMessage == null ? null
                : errorMessage.substring(0, Math.min(errorMessage.length(), 900)));
        consumeLogMapper.update(update, Wrappers.<SysMqConsumeLog>lambdaUpdate()
                .eq(SysMqConsumeLog::getMessageId, messageId)
                .eq(SysMqConsumeLog::getConsumerGroup, consumerGroup));
        return retryCount;
    }

    private SysMqConsumeLog find(String messageId, String consumerGroup) {
        return consumeLogMapper.selectOne(Wrappers.<SysMqConsumeLog>lambdaQuery()
                .eq(SysMqConsumeLog::getMessageId, messageId)
                .eq(SysMqConsumeLog::getConsumerGroup, consumerGroup));
    }
}
