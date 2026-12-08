package com.northstar.it.notification.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.security.DataScope;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.notification.entity.SysDeadLetterMessage;
import com.northstar.it.notification.mapper.SysDeadLetterMessageMapper;
import com.northstar.it.notification.vo.DeadLetterMessageVO;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class DeadLetterMessageServiceImplTest {

    @Mock
    private SysDeadLetterMessageMapper deadLetterMapper;
    @Mock
    private RabbitTemplate rabbitTemplate;

    private DeadLetterMessageServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new DeadLetterMessageServiceImpl(deadLetterMapper, rabbitTemplate);
        LoginUser user = new LoginUser();
        user.setUserId(1L);
        user.setRealName("管理员");
        user.setDataScope(DataScope.ALL);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void replayRejectsAlreadyHandledMessage() {
        when(deadLetterMapper.selectById(1L)).thenReturn(record("REPLAYED", "ticket.created"));

        BizException ex = catchThrowableOfType(() -> service.replay(1L), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION);
    }

    @Test
    void replayRejectsMessageWithoutOriginalRoutingKey() {
        when(deadLetterMapper.selectById(1L)).thenReturn(record("PENDING", null));

        BizException ex = catchThrowableOfType(() -> service.replay(1L), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.BUSINESS_RULE_VIOLATION);
    }

    @Test
    void replayResendsRawPayloadToOriginalRoutingKey() {
        SysDeadLetterMessage pending = record("PENDING", "ticket.created");
        when(deadLetterMapper.selectById(1L)).thenReturn(pending, record("REPLAYED", "ticket.created"));

        DeadLetterMessageVO vo = service.replay(1L);

        ArgumentCaptor<Message> messageCaptor = ArgumentCaptor.forClass(Message.class);
        verify(rabbitTemplate).send(eq("northstar.topic"), eq("ticket.created"), messageCaptor.capture());
        String body = new String(messageCaptor.getValue().getBody(), java.nio.charset.StandardCharsets.UTF_8);
        assertThat(body).contains("\"eventType\":\"ticket.created\"");
        assertThat(vo.getStatus()).isEqualTo("REPLAYED");
    }

    @Test
    void replayFailureKeepsMessageReplayable() {
        when(deadLetterMapper.selectById(1L)).thenReturn(record("PENDING", "ticket.created"));
        org.mockito.Mockito.doThrow(new IllegalStateException("broker down"))
                .when(rabbitTemplate).send(anyString(), anyString(), any(Message.class));

        BizException ex = catchThrowableOfType(() -> service.replay(1L), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.DEPENDENCY_UNAVAILABLE);
        ArgumentCaptor<SysDeadLetterMessage> captor = ArgumentCaptor.forClass(SysDeadLetterMessage.class);
        verify(deadLetterMapper).updateById(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo("FAILED");
    }

    @Test
    void recordTruncatesOverlongErrorMessage() {
        String longReason = "x".repeat(2000);

        service.recordDeadLetter("msg-1", "ticket.created", "northstar.topic", "ticket.created",
                "{}", longReason);

        ArgumentCaptor<SysDeadLetterMessage> captor = ArgumentCaptor.forClass(SysDeadLetterMessage.class);
        verify(deadLetterMapper).insert(captor.capture());
        assertThat(captor.getValue().getStatus()).isEqualTo("PENDING");
        assertThat(captor.getValue().getExceptionMessage()).hasSize(1000);
    }

    private SysDeadLetterMessage record(String status, String routingKey) {
        SysDeadLetterMessage record = new SysDeadLetterMessage();
        record.setId(1L);
        record.setMessageId("msg-1");
        record.setEventType("ticket.created");
        record.setRoutingKey(routingKey);
        record.setStatus(status);
        record.setReplayCount(0);
        record.setPayload("{\"messageId\":\"msg-1\",\"eventType\":\"ticket.created\"}");
        return record;
    }
}
