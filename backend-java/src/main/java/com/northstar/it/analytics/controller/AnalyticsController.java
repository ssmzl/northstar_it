package com.northstar.it.analytics.controller;

import com.northstar.it.analytics.service.AnalyticsService;
import com.northstar.it.analytics.vo.AiMetricsVO;
import com.northstar.it.analytics.vo.AnalyticsOverviewVO;
import com.northstar.it.analytics.vo.DistributionItemVO;
import com.northstar.it.analytics.vo.SlaMetricsVO;
import com.northstar.it.analytics.vo.TrendPointVO;
import com.northstar.it.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "服务分析")
@RestController
@RequestMapping("/api/v1/analytics")
@PreAuthorize("hasAuthority('analytics:view')")
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    public AnalyticsController(AnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @Operation(summary = "概览指标")
    @GetMapping("/overview")
    public Result<AnalyticsOverviewVO> overview(@RequestParam(defaultValue = "7d") String range) {
        return Result.success(analyticsService.overview(range));
    }

    @Operation(summary = "工单趋势")
    @GetMapping("/tickets/trend")
    public Result<List<TrendPointVO>> trend(@RequestParam(defaultValue = "30d") String range,
            @RequestParam(defaultValue = "day") String granularity) {
        return Result.success(analyticsService.trend(range, granularity));
    }

    @Operation(summary = "工单分布")
    @GetMapping("/tickets/distribution")
    public Result<List<DistributionItemVO>> distribution(@RequestParam(defaultValue = "status") String dimension,
            @RequestParam(defaultValue = "30d") String range) {
        return Result.success(analyticsService.distribution(dimension, range));
    }

    @Operation(summary = "SLA 指标")
    @GetMapping("/sla")
    public Result<SlaMetricsVO> sla(@RequestParam(defaultValue = "30d") String range) {
        return Result.success(analyticsService.sla(range));
    }

    @Operation(summary = "AI 与 Agent 指标")
    @GetMapping("/ai")
    public Result<AiMetricsVO> ai(@RequestParam(defaultValue = "30d") String range) {
        return Result.success(analyticsService.aiMetrics(range));
    }
}
