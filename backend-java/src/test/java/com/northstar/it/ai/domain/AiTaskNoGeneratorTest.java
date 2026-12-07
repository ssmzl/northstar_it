package com.northstar.it.ai.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.northstar.it.ai.mapper.AiTaskMapper;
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
class AiTaskNoGeneratorTest {

    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;
    @Mock
    private AiTaskMapper taskMapper;

    private AiTaskNoGenerator generator;
    private String day;

    @BeforeEach
    void setUp() {
        generator = new AiTaskNoGenerator(redisTemplate, taskMapper);
        day = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"));
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    void incrementsExistingSequence() {
        when(redisTemplate.hasKey(anyString())).thenReturn(true);
        when(valueOperations.increment(anyString())).thenReturn(7L);

        String taskNo = generator.next();

        assertThat(taskNo).isEqualTo("TASK-" + day + "-000007");
    }

    @Test
    void initializesSequenceFromDatabaseWhenCacheMissed() {
        when(redisTemplate.hasKey(anyString())).thenReturn(false);
        when(taskMapper.selectMaxSeq(day)).thenReturn(41);
        when(valueOperations.increment(anyString())).thenReturn(42L);

        String taskNo = generator.next();

        verify(valueOperations).setIfAbsent(eq("northstar:ai:task:seq:" + day), eq("41"),
                eq(Duration.ofDays(2)));
        assertThat(taskNo).isEqualTo("TASK-" + day + "-000042");
    }

    @Test
    void startsFromOneWhenDatabaseEmpty() {
        when(redisTemplate.hasKey(anyString())).thenReturn(false);
        when(taskMapper.selectMaxSeq(day)).thenReturn(null);
        when(valueOperations.increment(anyString())).thenReturn(1L);

        String taskNo = generator.next();

        verify(valueOperations).setIfAbsent(eq("northstar:ai:task:seq:" + day), eq("0"),
                any(Duration.class));
        assertThat(taskNo).isEqualTo("TASK-" + day + "-000001");
    }
}
