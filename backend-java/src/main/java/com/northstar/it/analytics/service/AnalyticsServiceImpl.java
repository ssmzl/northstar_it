package com.northstar.it.analytics.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.northstar.it.analytics.mapper.AnalyticsMapper;
import com.northstar.it.analytics.vo.AiMetricsVO;
import com.northstar.it.analytics.vo.AnalyticsOverviewVO;
import com.northstar.it.analytics.vo.DashboardSummaryVO;
import com.northstar.it.analytics.vo.DistributionItemVO;
import com.northstar.it.analytics.vo.SlaMetricsVO;
import com.northstar.it.analytics.vo.TrendPointVO;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.common.security.SecurityUtils;
import com.northstar.it.system.department.entity.SysDepartment;
import com.northstar.it.system.department.mapper.SysDepartmentMapper;
import com.northstar.it.ticket.domain.TicketDataScopeResolver;
import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.enums.TicketStatus;
import com.northstar.it.ticket.mapper.SysTicketMapper;
import com.northstar.it.ticket.service.TicketAssembler;
import com.northstar.it.ticket.vo.TicketListItemVO;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/**
 * 只读统计：所有指标来自数据库实时聚合，无数据返回 0 或 null。
 */
@Service
public class AnalyticsServiceImpl implements AnalyticsService {

    private static final int MAX_RANGE_DAYS = 90;

    private final SysTicketMapper ticketMapper;
    private final SysDepartmentMapper departmentMapper;
    private final AnalyticsMapper analyticsMapper;
    private final TicketAssembler ticketAssembler;
    private final TicketDataScopeResolver dataScopeResolver;

    public AnalyticsServiceImpl(SysTicketMapper ticketMapper, SysDepartmentMapper departmentMapper,
            AnalyticsMapper analyticsMapper, TicketAssembler ticketAssembler,
            TicketDataScopeResolver dataScopeResolver) {
        this.ticketMapper = ticketMapper;
        this.departmentMapper = departmentMapper;
        this.analyticsMapper = analyticsMapper;
        this.ticketAssembler = ticketAssembler;
        this.dataScopeResolver = dataScopeResolver;
    }

    @Override
    public AnalyticsOverviewVO overview(String range) {
        RangeWindow window = parseRange(range);
        long totalTickets = countCreated(window);
        long openTickets = countOpen();
        Double avgFirstResponse = averageFirstResponseMinutes(window);
        Double avgResolveHours = averageResolveHours(window);
        long closedCount = countClosed(window);
        long breachedCount = countBreachedClosed(window);
        Double slaRate = closedCount == 0 ? null : round((double) (closedCount - breachedCount) / closedCount);
        long aiCount = analyticsMapper.countAiSuggestions(window.from(), window.to());
        long aiAdopted = analyticsMapper.countAdoptedAiSuggestions(window.from(), window.to());
        Double aiAdoptionRate = aiCount == 0 ? null : round((double) aiAdopted / aiCount);
        return new AnalyticsOverviewVO(totalTickets, openTickets, avgFirstResponse, avgResolveHours, slaRate,
                breachedCount, aiCount, aiAdoptionRate);
    }

    @Override
    public List<TrendPointVO> trend(String range, String granularity) {
        RangeWindow window = parseRange(range);
        String datePattern = switch (granularity == null ? "day" : granularity.toLowerCase()) {
            case "day" -> "%Y-%m-%d";
            case "week" -> "%x-W%v";
            default -> throw new BizException(ErrorCode.PARAM_INVALID, "granularity 只能是 day 或 week");
        };
        QueryWrapper<SysTicket> wrapper = new QueryWrapper<>();
        wrapper.select("DATE_FORMAT(created_at, '" + datePattern + "') AS bucket", "COUNT(*) AS total")
                .ge("created_at", window.from())
                .lt("created_at", window.to())
                .groupBy("bucket")
                .orderByAsc("bucket");
        List<Map<String, Object>> rows = ticketMapper.selectMaps(wrapper);
        List<TrendPointVO> points = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            points.add(new TrendPointVO(asString(row.get("bucket")), asLong(row.get("total"))));
        }
        return points;
    }

    @Override
    public List<DistributionItemVO> distribution(String dimension, String range) {
        RangeWindow window = parseRange(range);
        String column = switch (dimension == null ? "status" : dimension.toLowerCase()) {
            case "status" -> "status";
            case "type" -> "type";
            case "priority" -> "priority";
            case "department" -> "department_id";
            default -> throw new BizException(ErrorCode.PARAM_INVALID, "dimension 取值非法");
        };
        QueryWrapper<SysTicket> wrapper = new QueryWrapper<>();
        wrapper.select(column + " AS dimension", "COUNT(*) AS total")
                .ge("created_at", window.from())
                .lt("created_at", window.to())
                .groupBy(column)
                .orderByDesc("total");
        List<Map<String, Object>> rows = ticketMapper.selectMaps(wrapper);
        Map<Long, String> departmentNames = new LinkedHashMap<>();
        if ("department_id".equals(column)) {
            List<Long> ids = rows.stream()
                    .map(row -> row.get("dimension"))
                    .filter(value -> value instanceof Number)
                    .map(value -> ((Number) value).longValue())
                    .toList();
            if (!ids.isEmpty()) {
                departmentMapper.selectBatchIds(ids)
                        .forEach((SysDepartment dept) -> departmentNames.put(dept.getId(), dept.getName()));
            }
        }
        List<DistributionItemVO> items = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            String key = asString(row.get("dimension"));
            String label = key;
            if ("department_id".equals(column)) {
                Long departmentId = key == null ? null : Long.valueOf(key);
                label = departmentId == null ? "未分配部门"
                        : departmentNames.getOrDefault(departmentId, "未知部门");
            }
            items.add(new DistributionItemVO(key, label, asLong(row.get("total"))));
        }
        return items;
    }

    @Override
    public SlaMetricsVO sla(String range) {
        RangeWindow window = parseRange(range);
        long closedCount = countClosed(window);
        long breachedCount = countBreachedClosed(window);
        Double slaRate = closedCount == 0 ? null : round((double) (closedCount - breachedCount) / closedCount);
        return new SlaMetricsVO(closedCount, breachedCount, slaRate,
                averageFirstResponseMinutes(window), averageResolveHours(window));
    }

    @Override
    public AiMetricsVO aiMetrics(String range) {
        RangeWindow window = parseRange(range);
        long suggestionCount = analyticsMapper.countAiSuggestions(window.from(), window.to());
        long adoptedCount = analyticsMapper.countAdoptedAiSuggestions(window.from(), window.to());
        long taskCount = analyticsMapper.countAiTasks(window.from(), window.to());
        long taskSuccessCount = analyticsMapper.countSuccessfulAiTasks(window.from(), window.to());
        long runCount = analyticsMapper.countAgentRuns(window.from(), window.to());
        long runSuccessCount = analyticsMapper.countSuccessfulAgentRuns(window.from(), window.to());
        // 无数据时不给出 0%，避免把“没有样本”误读为“全部失败”
        Double adoptionRate = suggestionCount == 0 ? null
                : round((double) adoptedCount / suggestionCount);
        Double taskSuccessRate = taskCount == 0 ? null
                : round((double) taskSuccessCount / taskCount);
        Double runSuccessRate = runCount == 0 ? null
                : round((double) runSuccessCount / runCount);
        return new AiMetricsVO(suggestionCount, adoptedCount, adoptionRate, taskCount,
                taskSuccessRate, runCount, runSuccessRate);
    }

    @Override
    public DashboardSummaryVO dashboard() {
        LoginUser user = SecurityUtils.currentUser();
        Long myOpen = countMyOpen(user.getUserId());
        Long myPendingConfirm = ticketMapper.selectCount(Wrappers.<SysTicket>lambdaQuery()
                .eq(SysTicket::getApplicantId, user.getUserId())
                .eq(SysTicket::getStatus, TicketStatus.PENDING_CONFIRM.name()));

        Long poolTickets = user.hasPermission("ticket:read:pool")
                ? ticketMapper.selectCount(Wrappers.<SysTicket>lambdaQuery()
                        .eq(SysTicket::getStatus, TicketStatus.PENDING_ASSIGN.name()))
                : null;
        Long assignedToMe = user.hasPermission("ticket:accept")
                ? ticketMapper.selectCount(Wrappers.<SysTicket>lambdaQuery()
                        .eq(SysTicket::getAssigneeId, user.getUserId())
                        .in(SysTicket::getStatus, TicketStatus.PENDING_PROCESS.name(),
                                TicketStatus.PROCESSING.name()))
                : null;
        Long slaAtRisk = null;
        if (user.hasPermission("analytics:view") || user.hasPermission("ticket:assign")) {
            QueryWrapper<SysTicket> wrapper = new QueryWrapper<>();
            dataScopeResolver.apply(wrapper, user);
            wrapper.notIn("status", TicketStatus.CLOSED.name(), TicketStatus.CANCELLED.name())
                    .and(condition -> condition.eq("sla_breached", 1)
                            .or()
                            .apply("(resolve_due_at IS NOT NULL AND resolve_due_at < NOW())"));
            slaAtRisk = ticketMapper.selectCount(wrapper);
        }

        QueryWrapper<SysTicket> recentWrapper = new QueryWrapper<>();
        dataScopeResolver.apply(recentWrapper, user);
        recentWrapper.orderByDesc("id").last("LIMIT 5");
        List<TicketListItemVO> recentTickets = ticketAssembler.toListItems(
                ticketMapper.selectList(recentWrapper));

        AnalyticsOverviewVO global = user.hasPermission("analytics:view") ? overview("7d") : null;
        return new DashboardSummaryVO(myOpen, myPendingConfirm, poolTickets, assignedToMe, slaAtRisk,
                recentTickets, global);
    }

    private Long countMyOpen(Long userId) {
        return ticketMapper.selectCount(Wrappers.<SysTicket>lambdaQuery()
                .eq(SysTicket::getApplicantId, userId)
                .notIn(SysTicket::getStatus, TicketStatus.CLOSED.name(), TicketStatus.CANCELLED.name()));
    }

    private long countCreated(RangeWindow window) {
        Long count = ticketMapper.selectCount(Wrappers.<SysTicket>lambdaQuery()
                .ge(SysTicket::getCreatedAt, window.from())
                .lt(SysTicket::getCreatedAt, window.to()));
        return count == null ? 0 : count;
    }

    private long countOpen() {
        Long count = ticketMapper.selectCount(Wrappers.<SysTicket>lambdaQuery()
                .notIn(SysTicket::getStatus, TicketStatus.CLOSED.name(), TicketStatus.CANCELLED.name()));
        return count == null ? 0 : count;
    }

    private long countClosed(RangeWindow window) {
        Long count = ticketMapper.selectCount(Wrappers.<SysTicket>lambdaQuery()
                .eq(SysTicket::getStatus, TicketStatus.CLOSED.name())
                .ge(SysTicket::getClosedAt, window.from())
                .lt(SysTicket::getClosedAt, window.to()));
        return count == null ? 0 : count;
    }

    private long countBreachedClosed(RangeWindow window) {
        Long count = ticketMapper.selectCount(Wrappers.<SysTicket>lambdaQuery()
                .eq(SysTicket::getStatus, TicketStatus.CLOSED.name())
                .eq(SysTicket::getSlaBreached, 1)
                .ge(SysTicket::getClosedAt, window.from())
                .lt(SysTicket::getClosedAt, window.to()));
        return count == null ? 0 : count;
    }

    private Double averageFirstResponseMinutes(RangeWindow window) {
        QueryWrapper<SysTicket> wrapper = new QueryWrapper<>();
        wrapper.select("AVG(TIMESTAMPDIFF(SECOND, created_at, first_response_at)) AS avg_seconds")
                .ge("created_at", window.from())
                .lt("created_at", window.to())
                .isNotNull("first_response_at");
        return firstRowDouble(wrapper, 60);
    }

    private Double averageResolveHours(RangeWindow window) {
        QueryWrapper<SysTicket> wrapper = new QueryWrapper<>();
        wrapper.select("AVG(TIMESTAMPDIFF(SECOND, created_at, closed_at)) AS avg_seconds")
                .ge("closed_at", window.from())
                .lt("closed_at", window.to())
                .isNotNull("closed_at");
        return firstRowDouble(wrapper, 3600);
    }

    private Double firstRowDouble(QueryWrapper<SysTicket> wrapper, double divisor) {
        List<Map<String, Object>> rows = ticketMapper.selectMaps(wrapper);
        // 聚合无数据时 MySQL 返回一行全 NULL，MyBatis 会映射为 null 元素
        if (rows.isEmpty() || rows.get(0) == null || rows.get(0).get("avg_seconds") == null) {
            return null;
        }
        return round(((Number) rows.get(0).get("avg_seconds")).doubleValue() / divisor);
    }

    private RangeWindow parseRange(String range) {
        String value = range == null || range.isBlank() ? "7d" : range.trim().toLowerCase();
        int days = switch (value) {
            case "7d" -> 7;
            case "30d" -> 30;
            case "90d" -> 90;
            default -> throw new BizException(ErrorCode.PARAM_INVALID, "range 只能是 7d、30d、90d");
        };
        if (days > MAX_RANGE_DAYS) {
            throw new BizException(ErrorCode.PARAM_INVALID, "统计区间不能超过 90 天");
        }
        LocalDateTime to = LocalDateTime.now();
        return new RangeWindow(to.minusDays(days), to);
    }

    private long asLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }

    private String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private Double round(double value) {
        return Math.round(value * 1000d) / 1000d;
    }

    private record RangeWindow(LocalDateTime from, LocalDateTime to) {
    }
}
