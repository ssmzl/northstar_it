package com.northstar.it.agent.mapper;

import java.time.LocalDateTime;

/**
 * 超时扫描候选项：运行开始时间与所属工作流的超时配置。
 */
public class AgentRunTimeoutCandidate {

    private Long runId;
    private String runNo;
    private LocalDateTime startedAt;
    private Integer timeoutSeconds;

    public Long getRunId() {
        return runId;
    }

    public void setRunId(Long runId) {
        this.runId = runId;
    }

    public String getRunNo() {
        return runNo;
    }

    public void setRunNo(String runNo) {
        this.runNo = runNo;
    }

    public LocalDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(LocalDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public Integer getTimeoutSeconds() {
        return timeoutSeconds;
    }

    public void setTimeoutSeconds(Integer timeoutSeconds) {
        this.timeoutSeconds = timeoutSeconds;
    }
}
