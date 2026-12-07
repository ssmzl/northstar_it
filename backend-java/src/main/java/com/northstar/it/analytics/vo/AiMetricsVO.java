package com.northstar.it.analytics.vo;

/**
 * AI 与 Agent 指标：全部来自真实表聚合，无数据时计数为 0、比例为 null（不伪装成 0%）。
 */
public class AiMetricsVO {

    private final long suggestionCount;
    private final long adoptedCount;
    private final Double adoptionRate;
    private final long taskCount;
    private final Double taskSuccessRate;
    private final long runCount;
    private final Double runSuccessRate;

    public AiMetricsVO(long suggestionCount, long adoptedCount, Double adoptionRate, long taskCount,
            Double taskSuccessRate, long runCount, Double runSuccessRate) {
        this.suggestionCount = suggestionCount;
        this.adoptedCount = adoptedCount;
        this.adoptionRate = adoptionRate;
        this.taskCount = taskCount;
        this.taskSuccessRate = taskSuccessRate;
        this.runCount = runCount;
        this.runSuccessRate = runSuccessRate;
    }

    public long getSuggestionCount() {
        return suggestionCount;
    }

    public long getAdoptedCount() {
        return adoptedCount;
    }

    public Double getAdoptionRate() {
        return adoptionRate;
    }

    public long getTaskCount() {
        return taskCount;
    }

    public Double getTaskSuccessRate() {
        return taskSuccessRate;
    }

    public long getRunCount() {
        return runCount;
    }

    public Double getRunSuccessRate() {
        return runSuccessRate;
    }
}
