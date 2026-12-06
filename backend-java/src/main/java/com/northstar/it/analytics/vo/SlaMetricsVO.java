package com.northstar.it.analytics.vo;

public class SlaMetricsVO {

    private final long closedCount;
    private final long breachedCount;
    private final Double slaRate;
    private final Double avgFirstResponseMinutes;
    private final Double avgResolveHours;

    public SlaMetricsVO(long closedCount, long breachedCount, Double slaRate,
            Double avgFirstResponseMinutes, Double avgResolveHours) {
        this.closedCount = closedCount;
        this.breachedCount = breachedCount;
        this.slaRate = slaRate;
        this.avgFirstResponseMinutes = avgFirstResponseMinutes;
        this.avgResolveHours = avgResolveHours;
    }

    public long getClosedCount() {
        return closedCount;
    }

    public long getBreachedCount() {
        return breachedCount;
    }

    public Double getSlaRate() {
        return slaRate;
    }

    public Double getAvgFirstResponseMinutes() {
        return avgFirstResponseMinutes;
    }

    public Double getAvgResolveHours() {
        return avgResolveHours;
    }
}
