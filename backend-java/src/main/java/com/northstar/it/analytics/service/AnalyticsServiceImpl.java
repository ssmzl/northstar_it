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
import com.northstar.it.ticket.domain.TicketSlaCriteria;
import com.northstar.it.ticket.entity.SysTicket;
import com.northstar.it.ticket.enums.TicketStatus;
import com.northstar.it.ticket.mapper.SysTicketMapper;
import com.northstar.it.ticket.service.TicketAssembler;
import com.northstar.it.ticket.vo.TicketListItemVO;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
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
    private static final DateTimeFormatter EXPORT_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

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
            // 与工单列表 slaStatus=ATTENTION 完全同一套条件，保证点进去的条数与卡片数字一致
            TicketSlaCriteria.apply(wrapper, TicketSlaCriteria.ATTENTION);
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

    @Override
    public ExportFile exportCsv(String range) {
        RangeWindow window = parseRange(range);
        List<String[]> rows = new ArrayList<>();
        rows.add(new String[] {"分类", "指标", "数值"});
        rows.add(new String[] {"元数据", "统计区间", rangeLabel(range)});
        rows.add(new String[] {"元数据", "区间起", window.from().format(EXPORT_TIME)});
        rows.add(new String[] {"元数据", "区间止", window.to().format(EXPORT_TIME)});
        rows.add(new String[] {"元数据", "导出时间", LocalDateTime.now().format(EXPORT_TIME)});

        AnalyticsOverviewVO overview = overview(range);
        rows.add(new String[] {"概览", "工单总数", String.valueOf(overview.getTotalTickets())});
        rows.add(new String[] {"概览", "未关闭工单", String.valueOf(overview.getOpenTickets())});
        rows.add(new String[] {"概览", "平均首响（分钟）", formatMetric(overview.getAvgFirstResponseMinutes())});
        rows.add(new String[] {"概览", "平均解决（小时）", formatMetric(overview.getAvgResolveHours())});
        rows.add(new String[] {"概览", "SLA 达成率", formatMetric(overview.getSlaRate())});
        rows.add(new String[] {"概览", "SLA 超时关闭数", String.valueOf(overview.getSlaBreachedCount())});
        rows.add(new String[] {"概览", "AI 建议数", String.valueOf(overview.getAiSuggestionCount())});
        rows.add(new String[] {"概览", "AI 采纳率", formatMetric(overview.getAiAdoptionRate())});

        SlaMetricsVO sla = sla(range);
        rows.add(new String[] {"SLA", "已关闭工单", String.valueOf(sla.getClosedCount())});
        rows.add(new String[] {"SLA", "超时关闭工单", String.valueOf(sla.getBreachedCount())});
        rows.add(new String[] {"SLA", "SLA 达成率", formatMetric(sla.getSlaRate())});
        rows.add(new String[] {"SLA", "平均首响（分钟）", formatMetric(sla.getAvgFirstResponseMinutes())});
        rows.add(new String[] {"SLA", "平均解决（小时）", formatMetric(sla.getAvgResolveHours())});

        appendDistribution(rows, "状态", distribution("status", range));
        appendDistribution(rows, "类型", distribution("type", range));
        appendDistribution(rows, "优先级", distribution("priority", range));
        for (TrendPointVO point : trend(range, "day")) {
            // 趋势按日展开，前缀固定便于在表格中排序与透视
            rows.add(new String[] {"趋势-日", point.getBucket() == null ? "未知" : point.getBucket(),
                    String.valueOf(point.getTotal())});
        }

        StringBuilder csv = new StringBuilder("\uFEFF");
        for (String[] row : rows) {
            for (int i = 0; i < row.length; i++) {
                if (i > 0) {
                    csv.append(',');
                }
                csv.append(escapeCsv(row[i]));
            }
            csv.append("\r\n");
        }
        String fileName = "northstar-analytics-" + rangeLabel(range) + "-"
                + LocalDateTime.now().format(FILE_TIME) + ".csv";
        return new ExportFile(fileName, csv.toString());
    }

    private void appendDistribution(List<String[]> rows, String dimensionLabel, List<DistributionItemVO> items) {
        for (DistributionItemVO item : items) {
            rows.add(new String[] {"分布-" + dimensionLabel, displayLabel(item), String.valueOf(item.getTotal())});
        }
    }

    /**
     * 状态/类型/优先级库中存的是枚举码，导出时补上中文，便于业务方直接阅读。
     */
    private String displayLabel(DistributionItemVO item) {
        String label = item.getLabel();
        if (label != null && !label.equals(item.getKey())) {
            return label;
        }
        String key = item.getKey();
        if (key == null) {
            return "未设置";
        }
        String translated = switch (key) {
            case "PENDING_ASSIGN" -> "待分派";
            case "PENDING_PROCESS" -> "待处理";
            case "PROCESSING" -> "处理中";
            case "PENDING_CONFIRM" -> "待用户确认";
            case "RESOLVED" -> "已解决";
            case "CLOSED" -> "已关闭";
            case "REJECTED" -> "已驳回";
            case "CANCELLED" -> "已撤销";
            case "INCIDENT" -> "故障报修";
            case "ACCESS_REQUEST" -> "权限申请";
            case "SERVICE_REQUEST" -> "服务请求";
            case "LOW" -> "低";
            case "MEDIUM" -> "中";
            case "HIGH" -> "高";
            case "URGENT" -> "紧急";
            default -> null;
        };
        // 保留原始码，避免只有中文时无法回查
        return translated == null ? key : translated + "（" + key + "）";
    }

    private String formatMetric(Double value) {
        // 空值导出为空单元格，而不是 0，避免把“无样本”误读成指标为 0
        return value == null ? "" : String.valueOf(value);
    }

    private String rangeLabel(String range) {
        return switch (range == null || range.isBlank() ? "7d" : range.trim().toLowerCase()) {
            case "7d" -> "近7天";
            case "30d" -> "近30天";
            case "90d" -> "近90天";
            default -> "近7天";
        };
    }

    /**
     * CSV 转义：含分隔符、引号或换行时加引号，并阻止以 = + - @ 开头的取值被当成公式执行。
     */
    private String escapeCsv(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        String text = value;
        char first = text.charAt(0);
        if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
            text = "'" + text;
        }
        if (text.indexOf(',') >= 0 || text.indexOf('"') >= 0
                || text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0) {
            return '"' + text.replace("\"", "\"\"") + '"';
        }
        return text;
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
