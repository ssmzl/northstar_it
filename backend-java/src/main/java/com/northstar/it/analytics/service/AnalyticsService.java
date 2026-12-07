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
}
