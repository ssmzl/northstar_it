package com.northstar.it.analytics.service;

import com.northstar.it.analytics.vo.AiMetricsVO;
import com.northstar.it.analytics.vo.AnalyticsOverviewVO;
import com.northstar.it.analytics.vo.DashboardSummaryVO;
import com.northstar.it.analytics.vo.DistributionItemVO;
import com.northstar.it.analytics.vo.SlaMetricsVO;
import com.northstar.it.analytics.vo.TrendPointVO;
import java.util.List;

public interface AnalyticsService {

    AnalyticsOverviewVO overview(String range);

    List<TrendPointVO> trend(String range, String granularity);

    List<DistributionItemVO> distribution(String dimension, String range);

    SlaMetricsVO sla(String range);

    AiMetricsVO aiMetrics(String range);

    DashboardSummaryVO dashboard();

    /**
     * 导出聚合指标 CSV（不含工单明细，避免通过导出绕过列表的数据范围限制）。
     */
    ExportFile exportCsv(String range);

    /**
     * 导出结果：文件名 + 文件内容（含 UTF-8 BOM，便于 Excel 直接打开）。
     */
    record ExportFile(String fileName, String content) {
    }
}
