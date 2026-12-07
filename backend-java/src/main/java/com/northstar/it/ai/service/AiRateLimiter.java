package com.northstar.it.ai.service;

import com.northstar.it.ai.config.AiProperties;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 单用户 AI 请求限流：Redis INCR 按分钟计数，首次自增后设置 90 秒过期。
 * Redis 不可用时降级放行，不能因为缓存故障阻断问答。
 */
@Component
public class AiRateLimiter {

    private static final Logger log = LoggerFactory.getLogger(AiRateLimiter.class);

    static final String KEY_PREFIX = "northstar:rate:ai:";
    private static final DateTimeFormatter MINUTE_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMddHHmm");
    private static final Duration KEY_TTL = Duration.ofSeconds(90);

    private final StringRedisTemplate redisTemplate;
    private final AiProperties aiProperties;

    public AiRateLimiter(StringRedisTemplate redisTemplate, AiProperties aiProperties) {
        this.redisTemplate = redisTemplate;
        this.aiProperties = aiProperties;
    }

    /**
     * 超过每分钟上限抛出 42901；Redis 异常时只记录告警并放行。
     */
    public void check(Long userId) {
        if (userId == null) {
            return;
        }
        String key = KEY_PREFIX + userId + ":" + LocalDateTime.now().format(MINUTE_FORMATTER);
        Long count;
        try {
            count = redisTemplate.opsForValue().increment(key);
            if (count != null && count == 1L) {
                redisTemplate.expire(key, KEY_TTL);
            }
        } catch (RuntimeException ex) {
            log.warn("AI 限流检查失败，已降级放行 userId={} error={}", userId, ex.getClass().getSimpleName());
            return;
        }
        int limit = Math.max(1, aiProperties.getRateLimitPerMinute());
        if (count != null && count > limit) {
            throw new BizException(ErrorCode.TOO_MANY_REQUESTS, "AI 请求过于频繁，请稍后重试");
        }
    }
}
