package com.northstar.it.agent.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.northstar.it.agent.mapper.AgentWorkflowRunMapper;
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
class AgentRunNumberGeneratorTest {

    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;
    @Mock
    private AgentWorkflowRunMapper runMapper;

    private AgentRunNumberGenerator generator;
    private String day;

    @BeforeEach
    void setUp() {
        generator = new AgentRunNumberGenerator(redisTemplate, runMapper);
        day = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    void incrementsExistingSequence() {
        when(redisTemplate.hasKey(anyString())).thenReturn(true);
        when(valueOperations.increment(anyString())).thenReturn(7L);

        String runNo = generator.next();

        assertThat(runNo).isEqualTo("RUN-" + day + "-0007");
    }

    @Test
    void initializesSequenceFromDatabaseWhenCacheMissed() {
        when(redisTemplate.hasKey(anyString())).thenReturn(false);
        when(runMapper.selectMaxSeq(day)).thenReturn(41);
        when(valueOperations.increment(anyString())).thenReturn(42L);

        String runNo = generator.next();

        verify(valueOperations).setIfAbsent(eq("northstar:agent:run:seq:" + day), eq("41"),
                eq(Duration.ofDays(2)));
        assertThat(runNo).isEqualTo("RUN-" + day + "-0042");
    }

    @Test
    void startsFromOneWhenDatabaseEmpty() {
        when(redisTemplate.hasKey(anyString())).thenReturn(false);
        when(runMapper.selectMaxSeq(day)).thenReturn(null);
        when(valueOperations.increment(anyString())).thenReturn(1L);

        String runNo = generator.next();

        verify(valueOperations).setIfAbsent(eq("northstar:agent:run:seq:" + day), eq("0"),
                any(Duration.class));
        assertThat(runNo).isEqualTo("RUN-" + day + "-0001");
    }
}
