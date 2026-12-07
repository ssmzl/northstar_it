package com.northstar.it.ai.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.northstar.it.ai.config.AiProperties;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import java.time.Duration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
class AiRateLimiterTest {

    private static final String USER_KEY_PREFIX = "northstar:rate:ai:9:";

    @Mock
    private StringRedisTemplate redisTemplate;
    @Mock
    private ValueOperations<String, String> valueOperations;

    private AiRateLimiter rateLimiter;

    @BeforeEach
    void setUp() {
        AiProperties properties = new AiProperties();
        properties.setRateLimitPerMinute(20);
        rateLimiter = new AiRateLimiter(redisTemplate, properties);
    }

    @Test
    void rejectsWhenMinuteLimitExceeded() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment(startsWith(USER_KEY_PREFIX))).thenReturn(21L);

        BizException ex = catchThrowableOfType(() -> rateLimiter.check(9L), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.TOO_MANY_REQUESTS);
        verify(redisTemplate, never()).expire(anyString(), any(Duration.class));
    }

    @Test
    void allowsRequestWithinLimit() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment(startsWith(USER_KEY_PREFIX))).thenReturn(20L);

        assertThatCode(() -> rateLimiter.check(9L)).doesNotThrowAnyException();
    }

    @Test
    void setsExpiryOnFirstRequestOfMinute() {
        when(redisTemplate.opsForValue()).thenReturn(valueOperations);
        when(valueOperations.increment(startsWith(USER_KEY_PREFIX))).thenReturn(1L);

        rateLimiter.check(9L);

        verify(redisTemplate).expire(startsWith(USER_KEY_PREFIX), eq(Duration.ofSeconds(90)));
    }

    @Test
    void degradesToAllowWhenRedisUnavailable() {
        when(redisTemplate.opsForValue()).thenThrow(new IllegalStateException("redis down"));

        assertThatCode(() -> rateLimiter.check(9L)).doesNotThrowAnyException();
    }
}
