package com.northstar.it.ticket.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.northstar.it.ticket.enums.TicketType;
import com.northstar.it.ticket.mapper.SysTicketMapper;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
class TicketNoGeneratorTest {

    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;
    @Mock
    private SysTicketMapper ticketMapper;

    private TicketNoGenerator generator;
    private String month;

    @BeforeEach
    void setUp() {
        generator = new TicketNoGenerator(redisTemplate, ticketMapper);
        month = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    void incrementsExistingSequence() {
        when(redisTemplate.hasKey(anyString())).thenReturn(true);
        when(valueOperations.increment(anyString())).thenReturn(7L);

        String ticketNo = generator.next(TicketType.INCIDENT);

        assertThat(ticketNo).isEqualTo("INC-" + month + "-0007");
    }

    @Test
    void initializesSequenceFromDatabaseWhenCacheMissed() {
        when(redisTemplate.hasKey(anyString())).thenReturn(false);
        when(ticketMapper.selectMaxSeq("REQ", month)).thenReturn(41);
        when(valueOperations.increment(anyString())).thenReturn(42L);

        String ticketNo = generator.next(TicketType.ACCESS_REQUEST);

        verify(valueOperations).setIfAbsent(eq("northstar:ticket:seq:REQ:" + month), eq("41"), any(Duration.class));
        assertThat(ticketNo).isEqualTo("REQ-" + month + "-0042");
    }
}
