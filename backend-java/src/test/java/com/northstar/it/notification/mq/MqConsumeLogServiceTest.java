package com.northstar.it.notification.mq;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.northstar.it.notification.entity.SysMqConsumeLog;
import com.northstar.it.notification.mapper.SysMqConsumeLogMapper;
import java.time.LocalDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class MqConsumeLogServiceTest {

    private static final String MESSAGE_ID = "msg-1";
    private static final String GROUP = "northstar-ticket-created";

    @Mock
    private SysMqConsumeLogMapper consumeLogMapper;

    @Test
    void firstDeliveryIsAllowed() {
        when(consumeLogMapper.selectOne(any())).thenReturn(null);
        MqConsumeLogService service = new MqConsumeLogService(consumeLogMapper);

        assertThat(service.tryStart(MESSAGE_ID, GROUP, "ticket.created")).isTrue();
    }

    @Test
    void processedMessageIsSkipped() {
        when(consumeLogMapper.selectOne(any())).thenReturn(record("SUCCESS", 0, LocalDateTime.now()));
        MqConsumeLogService service = new MqConsumeLogService(consumeLogMapper);

        assertThat(service.tryStart(MESSAGE_ID, GROUP, "ticket.created")).isFalse();
    }

    @Test
    void recentProcessingMessageIsSkipped() {
        when(consumeLogMapper.selectOne(any())).thenReturn(record("PROCESSING", 0, LocalDateTime.now()));
        MqConsumeLogService service = new MqConsumeLogService(consumeLogMapper);

        assertThat(service.tryStart(MESSAGE_ID, GROUP, "ticket.created")).isFalse();
    }

    @Test
    void staleProcessingMessageCanBeRetried() {
        when(consumeLogMapper.selectOne(any()))
                .thenReturn(record("PROCESSING", 0, LocalDateTime.now().minusMinutes(10)));
        MqConsumeLogService service = new MqConsumeLogService(consumeLogMapper);

        assertThat(service.tryStart(MESSAGE_ID, GROUP, "ticket.created")).isTrue();
    }

    @Test
    void failedMessageCanBeRetriedAndMarkedDeadAtLimit() {
        when(consumeLogMapper.selectOne(any()))
                .thenReturn(record("FAILED", 2, LocalDateTime.now().minusMinutes(1)));
        MqConsumeLogService service = new MqConsumeLogService(consumeLogMapper);

        assertThat(service.markFailed(MESSAGE_ID, GROUP, "boom")).isEqualTo(3);
    }

    private SysMqConsumeLog record(String status, int retryCount, LocalDateTime updatedAt) {
        SysMqConsumeLog log = new SysMqConsumeLog();
        log.setId(1L);
        log.setMessageId(MESSAGE_ID);
        log.setConsumerGroup(GROUP);
        log.setStatus(status);
        log.setRetryCount(retryCount);
        log.setCreatedAt(updatedAt);
        log.setUpdatedAt(updatedAt);
        return log;
    }
}
