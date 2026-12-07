package com.northstar.it.ai.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * AI 能力配置：单用户限流、工单创建后自动预生成建议、对话历史条数。
 */
@Component
@ConfigurationProperties(prefix = "northstar.ai")
public class AiProperties {

    private int rateLimitPerMinute = 20;
    private boolean autoTriageEnabled = true;
    private int historyLimit = 10;

    public int getRateLimitPerMinute() {
        return rateLimitPerMinute;
    }

    public void setRateLimitPerMinute(int rateLimitPerMinute) {
        this.rateLimitPerMinute = rateLimitPerMinute;
    }

    public boolean isAutoTriageEnabled() {
        return autoTriageEnabled;
    }

    public void setAutoTriageEnabled(boolean autoTriageEnabled) {
        this.autoTriageEnabled = autoTriageEnabled;
    }

    public int getHistoryLimit() {
        return historyLimit;
    }

    public void setHistoryLimit(int historyLimit) {
        this.historyLimit = historyLimit;
    }
}
