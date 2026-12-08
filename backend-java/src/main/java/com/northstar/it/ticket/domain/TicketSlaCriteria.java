package com.northstar.it.ticket.domain;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.enums.TicketStatus;
import java.time.Duration;
import java.time.LocalDateTime;

/**
 * SLA 口径的唯一定义处：工单列表筛选、行内 SLA 标签、工作台指标卡都从这里取值，
 * 避免“卡片数字”和“点进去的列表条数”不一致。
 *
 * <p>判定规则（created_at → resolve_due_at 的剩余时间低于总时长 20% 视为临期）：
 * <ul>
 *   <li>BREACHED：已超时。已关闭工单看 sla_breached 标记；未关闭工单看 resolve_due_at 是否已过。</li>
 *   <li>AT_RISK：未关闭、未超时，且剩余时间不足总时长 20%。</li>
 *   <li>NORMAL：其余情况（含已关闭且未超时）。</li>
 *   <li>ATTENTION：未关闭且（已超时 或 临期）的并集，用于工作台“SLA 临期 / 超时”指标卡。</li>
 * </ul>
 */
public final class TicketSlaCriteria {

    public static final String NORMAL = "NORMAL";
    public static final String AT_RISK = "AT_RISK";
    public static final String BREACHED = "BREACHED";
    public static final String ATTENTION = "ATTENTION";

    /** 未进入终态：已关闭 / 已撤销之外的工单 */
    private static final String OPEN_STATE = "status NOT IN ('CLOSED', 'CANCELLED')";
    /** 解决时限已过（未关闭工单用实时时间判断） */
    private static final String OVERDUE = "(resolve_due_at IS NOT NULL AND resolve_due_at < NOW())";
    /** 临期阈值：NOW() + (解决时限 - 创建时间) * 20% */
    private static final String AT_RISK_THRESHOLD =
            "DATE_ADD(NOW(), INTERVAL (TIMESTAMPDIFF(SECOND, created_at, resolve_due_at) * 0.2) SECOND)";

    private static final String BREACHED_SQL =
            "(sla_breached = 1 OR (" + OPEN_STATE + " AND " + OVERDUE + "))";
    private static final String AT_RISK_SQL = "(" + OPEN_STATE + " AND sla_breached = 0 AND resolve_due_at IS NOT NULL"
            + " AND resolve_due_at >= NOW() AND resolve_due_at < " + AT_RISK_THRESHOLD + ")";
    private static final String NORMAL_SQL = "(sla_breached = 0 AND (status IN ('CLOSED', 'CANCELLED')"
            + " OR resolve_due_at IS NULL OR resolve_due_at >= " + AT_RISK_THRESHOLD + "))";
    private static final String ATTENTION_SQL = "(" + OPEN_STATE + " AND (sla_breached = 1"
            + " OR (resolve_due_at IS NOT NULL AND resolve_due_at < " + AT_RISK_THRESHOLD + ")))";

    private TicketSlaCriteria() {
    }

    /**
     * 把 SLA 筛选条件追加到查询条件上。取值非法时抛参数异常，而不是静默忽略。
     */
    public static void apply(QueryWrapper<SysTicket> wrapper, String slaStatus) {
        if (slaStatus == null || slaStatus.isBlank()) {
            return;
        }
        switch (slaStatus.trim().toUpperCase()) {
            case BREACHED -> wrapper.apply(BREACHED_SQL);
            case AT_RISK -> wrapper.apply(AT_RISK_SQL);
            case NORMAL -> wrapper.apply(NORMAL_SQL);
            case ATTENTION -> wrapper.apply(ATTENTION_SQL);
            default -> throw new BizException(ErrorCode.PARAM_INVALID, "slaStatus 取值非法");
        }
    }

    /**
     * 单条工单的 SLA 状态，规则与 {@link #apply} 的 SQL 完全一致（便于前端标签和筛选结果对齐）。
     * ATTENTION 是 AT_RISK 与“未关闭已超时”的并集，不作为单条工单的状态返回。
     */
    public static String statusOf(SysTicket ticket) {
        if (ticket.getStatus() == null) {
            return NORMAL;
        }
        TicketStatus status = TicketStatus.valueOf(ticket.getStatus());
        boolean breachedFlag = ticket.getSlaBreached() != null && ticket.getSlaBreached() == 1;
        if (status.isTerminal()) {
            return breachedFlag ? BREACHED : NORMAL;
        }
        if (breachedFlag) {
            return BREACHED;
        }
        LocalDateTime dueAt = ticket.getResolveDueAt();
        if (dueAt == null) {
            return NORMAL;
        }
        LocalDateTime now = LocalDateTime.now();
        if (now.isAfter(dueAt)) {
            return BREACHED;
        }
        LocalDateTime createdAt = ticket.getCreatedAt() == null ? now : ticket.getCreatedAt();
        long totalSeconds = Duration.between(createdAt, dueAt).getSeconds();
        long remainingSeconds = Duration.between(now, dueAt).getSeconds();
        if (totalSeconds > 0 && remainingSeconds < totalSeconds * 0.2) {
            return AT_RISK;
        }
        return NORMAL;
    }
}
