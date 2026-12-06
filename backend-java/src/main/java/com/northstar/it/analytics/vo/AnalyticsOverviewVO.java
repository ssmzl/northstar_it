package com.northstar.it.analytics.vo;

/**
 * 概览指标。无数据时数值为 0，{@code slaRate} 无已关闭工单时为 null。
 */
public class AnalyticsOverviewVO {

    private final long totalTickets;
    private final long openTickets;
    private final Double avgFirstResponseMinutes;
    private final Double avgResolveHours;
    private final Double slaRate;
    private final long slaBreachedCount;
    private final long aiSuggestionCount;
    private final Double aiAdoptionRate;

    public AnalyticsOverviewVO(long totalTickets, long openTickets, Double avgFirstResponseMinutes,
            Double avgResolveHours, Double slaRate, long slaBreachedCount, long aiSuggestionCount,
            Double aiAdoptionRate) {
        this.totalTickets = totalTickets;
        this.openTickets = openTickets;
        this.avgFirstResponseMinutes = avgFirstResponseMinutes;
        this.avgResolveHours = avgResolveHours;
        this.slaRate = slaRate;
        this.slaBreachedCount = slaBreachedCount;
        this.aiSuggestionCount = aiSuggestionCount;
        this.aiAdoptionRate = aiAdoptionRate;
    }

    public long getTotalTickets() {
        return totalTickets;
    }

    public long getOpenTickets() {
        return openTickets;
    }

    public Double getAvgFirstResponseMinutes() {
        return avgFirstResponseMinutes;
    }

    public Double getAvgResolveHours() {
        return avgResolveHours;
    }

    public Double getSlaRate() {
        return slaRate;
    }

    public long getSlaBreachedCount() {
        return slaBreachedCount;
    }

    public long getAiSuggestionCount() {
        return aiSuggestionCount;
    }

    public Double getAiAdoptionRate() {
        return aiAdoptionRate;
    }
}
