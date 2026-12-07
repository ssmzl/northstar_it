package com.northstar.it.agent.domain;

import com.northstar.it.agent.mapper.AgentWorkflowRunMapper;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 运行业务编号：{@code RUN-yyyyMMdd-4 位序号}。
 * Redis 自增为主，缓存未命中时从当天数据库最大序号初始化；数据库唯一约束是最后防线，
 * 冲突由 AgentRunService 重试处理。
 */
@Component
public class AgentRunNumberGenerator {

    static final String KEY_PREFIX = "northstar:agent:run:seq:";
    private static final Duration KEY_TTL = Duration.ofDays(2);
    private static final DateTimeFormatter DAY_FORMATTER = DateTimeFormatter.ofPattern("yyyyMMdd");

    private final StringRedisTemplate redisTemplate;
    private final AgentWorkflowRunMapper runMapper;

    public AgentRunNumberGenerator(StringRedisTemplate redisTemplate, AgentWorkflowRunMapper runMapper) {
        this.redisTemplate = redisTemplate;
        this.runMapper = runMapper;
    }

    public String next() {
        String day = LocalDate.now().format(DAY_FORMATTER);
        String key = KEY_PREFIX + day;
        if (!Boolean.TRUE.equals(redisTemplate.hasKey(key))) {
            Integer maxSeq = runMapper.selectMaxSeq(day);
            int initial = maxSeq == null ? 0 : maxSeq;
            // setIfAbsent 避免并发请求互相覆盖已自增的序列
            redisTemplate.opsForValue().setIfAbsent(key, String.valueOf(initial), KEY_TTL);
        }
        Long seq = redisTemplate.opsForValue().increment(key);
        if (seq == null) {
            throw new BizException(ErrorCode.DEPENDENCY_UNAVAILABLE, "运行编号生成失败，请稍后重试");
        }
        return String.format("RUN-%s-%04d", day, seq);
    }
}
