package com.northstar.it.ticket.domain;

import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.ticket.enums.TicketType;
import com.northstar.it.ticket.mapper.SysTicketMapper;
import java.time.Duration;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 工单业务编号：{@code 前缀-yyyyMM-4 位序号}。
 * Redis 自增为主，缓存未命中时从数据库最大序号初始化；数据库唯一约束是最后防线。
 */
@Component
public class TicketNoGenerator {

    private static final String KEY_PREFIX = "northstar:ticket:seq:";
    private static final Duration KEY_TTL = Duration.ofDays(40);
    private static final DateTimeFormatter MONTH_FORMATTER = DateTimeFormatter.ofPattern("yyyyMM");

    private final StringRedisTemplate redisTemplate;
    private final SysTicketMapper ticketMapper;

    public TicketNoGenerator(StringRedisTemplate redisTemplate, SysTicketMapper ticketMapper) {
        this.redisTemplate = redisTemplate;
        this.ticketMapper = ticketMapper;
    }

    public String next(TicketType type) {
        String month = LocalDate.now().format(MONTH_FORMATTER);
        String key = KEY_PREFIX + type.getPrefix() + ":" + month;
        if (!Boolean.TRUE.equals(redisTemplate.hasKey(key))) {
            Integer maxSeq = ticketMapper.selectMaxSeq(type.getPrefix(), month);
            int initial = maxSeq == null ? 0 : maxSeq;
            // setIfAbsent 避免并发请求互相覆盖已自增的序列
            redisTemplate.opsForValue().setIfAbsent(key, String.valueOf(initial), KEY_TTL);
        }
        Long seq = redisTemplate.opsForValue().increment(key);
        if (seq == null) {
            throw new BizException(ErrorCode.DEPENDENCY_UNAVAILABLE, "工单编号生成失败，请稍后重试");
        }
        return String.format("%s-%s-%04d", type.getPrefix(), month, seq);
    }
}
