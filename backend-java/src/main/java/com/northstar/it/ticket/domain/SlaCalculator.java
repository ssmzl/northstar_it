package com.northstar.it.ticket.domain;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.northstar.it.ticket.entity.SysSlaPolicy;
import com.northstar.it.ticket.enums.TicketPriority;
import com.northstar.it.ticket.mapper.SysSlaPolicyMapper;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * SLA 截止时间计算。策略来自 {@code sys_sla_policy}，缺失时回退到默认值。
 */
@Component
public class SlaCalculator {

    private static final Map<TicketPriority, int[]> DEFAULT_MINUTES = new EnumMap<>(TicketPriority.class);

    static {
        // {首次响应分钟, 解决分钟}，与 docs/requirements.md 3.3 的演示默认值一致
        DEFAULT_MINUTES.put(TicketPriority.URGENT, new int[] {15, 240});
        DEFAULT_MINUTES.put(TicketPriority.HIGH, new int[] {30, 480});
        DEFAULT_MINUTES.put(TicketPriority.MEDIUM, new int[] {120, 1440});
        DEFAULT_MINUTES.put(TicketPriority.LOW, new int[] {480, 4320});
    }

    private final SysSlaPolicyMapper slaPolicyMapper;

    public SlaCalculator(SysSlaPolicyMapper slaPolicyMapper) {
        this.slaPolicyMapper = slaPolicyMapper;
    }

    public Deadlines calculate(String priorityValue, LocalDateTime baseTime) {
        TicketPriority priority = parse(priorityValue);
        SysSlaPolicy policy = slaPolicyMapper.selectOne(Wrappers.<SysSlaPolicy>lambdaQuery()
                .eq(SysSlaPolicy::getPriority, priority.name())
                .eq(SysSlaPolicy::getEnabled, 1)
                .last("LIMIT 1"));
        int[] defaults = DEFAULT_MINUTES.get(priority);
        int firstResponseMinutes = policy == null || policy.getFirstResponseMinutes() == null
                ? defaults[0] : policy.getFirstResponseMinutes();
        int resolveMinutes = policy == null || policy.getResolveMinutes() == null
                ? defaults[1] : policy.getResolveMinutes();
        return new Deadlines(baseTime.plusMinutes(firstResponseMinutes), baseTime.plusMinutes(resolveMinutes));
    }

    public static TicketPriority parse(String priorityValue) {
        if (priorityValue == null) {
            return TicketPriority.MEDIUM;
        }
        try {
            return TicketPriority.valueOf(priorityValue);
        } catch (IllegalArgumentException ex) {
            return TicketPriority.MEDIUM;
        }
    }

    public record Deadlines(LocalDateTime firstResponseDueAt, LocalDateTime resolveDueAt) {
    }
}
