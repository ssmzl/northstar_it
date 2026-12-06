package com.northstar.it.system.auth.service;

import com.northstar.it.common.security.JwtProperties;
import java.time.Duration;
import java.util.Set;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 刷新令牌登记表：{@code jti → userId}，并维护每个用户的令牌集合，便于改密时整体失效。
 */
@Component
public class RefreshTokenStore {

    private static final String TOKEN_KEY_PREFIX = "northstar:auth:refresh:";
    private static final String USER_KEY_PREFIX = "northstar:auth:refresh:user:";

    private final StringRedisTemplate redisTemplate;
    private final Duration ttl;

    public RefreshTokenStore(StringRedisTemplate redisTemplate, JwtProperties properties) {
        this.redisTemplate = redisTemplate;
        this.ttl = Duration.ofSeconds(properties.getRefreshTokenTtlSeconds());
    }

    public void save(Long userId, String jti) {
        redisTemplate.opsForValue().set(TOKEN_KEY_PREFIX + jti, String.valueOf(userId), ttl);
        String userKey = USER_KEY_PREFIX + userId;
        redisTemplate.opsForSet().add(userKey, jti);
        redisTemplate.expire(userKey, ttl);
    }

    public boolean exists(Long userId, String jti) {
        String owner = redisTemplate.opsForValue().get(TOKEN_KEY_PREFIX + jti);
        return owner != null && owner.equals(String.valueOf(userId));
    }

    public void remove(Long userId, String jti) {
        redisTemplate.delete(TOKEN_KEY_PREFIX + jti);
        redisTemplate.opsForSet().remove(USER_KEY_PREFIX + userId, jti);
    }

    public void removeAll(Long userId) {
        String userKey = USER_KEY_PREFIX + userId;
        Set<String> jtis = redisTemplate.opsForSet().members(userKey);
        if (jtis != null) {
            jtis.forEach(jti -> redisTemplate.delete(TOKEN_KEY_PREFIX + jti));
        }
        redisTemplate.delete(userKey);
    }
}
