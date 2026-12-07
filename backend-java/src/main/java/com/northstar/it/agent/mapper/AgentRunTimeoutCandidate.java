package com.northstar.it.agent.mapper;

import java.time.LocalDateTime;

/**
 * 超时扫描候选项：运行状态、判定基准时间（RUNNING 用 started_at，PENDING 用 created_at）
 * 与所属工作流的超时配置。
 */
public class AgentRunTimeoutCandidate {

    private Long runId;
    private String runNo;
    private String status;
    private LocalDateTime startedAt;
    private LocalDateTime createdAt;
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

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public LocalDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(LocalDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public Integer getTimeoutSeconds() {
        return timeoutSeconds;
    }

    public void setTimeoutSeconds(Integer timeoutSeconds) {
        this.timeoutSeconds = timeoutSeconds;
    }
}
