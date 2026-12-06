package com.northstar.it.system.auth.service;

import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import java.time.Duration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 登录失败限流：同一来源每分钟最多 5 次失败，防止密码爆破。
 */
@Component
public class LoginAttemptGuard {

    private static final int MAX_FAILURES = 5;
    private static final Duration WINDOW = Duration.ofMinutes(1);
    private static final String KEY_PREFIX = "northstar:rate:login:";

    private final StringRedisTemplate redisTemplate;

    public LoginAttemptGuard(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public void checkAllowed(String ip) {
        String value = redisTemplate.opsForValue().get(KEY_PREFIX + ip);
        if (value != null && Integer.parseInt(value) >= MAX_FAILURES) {
            throw new BizException(ErrorCode.TOO_MANY_REQUESTS, "登录失败次数过多，请稍后再试");
        }
    }

    public void recordFailure(String ip) {
        Long count = redisTemplate.opsForValue().increment(KEY_PREFIX + ip);
        if (count != null && count == 1L) {
            redisTemplate.expire(KEY_PREFIX + ip, WINDOW);
        }
    }

    public void clear(String ip) {
        redisTemplate.delete(KEY_PREFIX + ip);
    }
}
