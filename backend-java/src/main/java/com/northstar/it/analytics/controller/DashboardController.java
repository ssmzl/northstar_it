package com.northstar.it.analytics.controller;

import com.northstar.it.analytics.service.AnalyticsService;
import com.northstar.it.analytics.vo.DashboardSummaryVO;
import com.northstar.it.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "工作台")
@RestController
@RequestMapping("/api/v1/dashboard")
public class DashboardController {

    private final AnalyticsService analyticsService;

    public DashboardController(AnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @Operation(summary = "工作台摘要")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/summary")
    public Result<DashboardSummaryVO> summary() {
        return Result.success(analyticsService.dashboard());
    }
}
