package com.northstar.it.agent.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.northstar.it.common.integration.dto.PythonChatStep;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Python → Java 工作流运行回写，与 docs/api-contracts.md 第 12 节保持一致。
 * Java 以 runNo 为唯一幂等键，不使用回传的 workflowCode/workflowVersion/input 覆盖本地事实。
 */
public class AgentRunCallbackRequest {

    @NotBlank(message = "runNo 不能为空")
    @Size(max = 40, message = "runNo 长度不能超过 40")
    private String runNo;

    @Size(max = 64, message = "workflowCode 长度不能超过 64")
    private String workflowCode;

    private Integer workflowVersion;

    @NotBlank(message = "status 不能为空")
    @Size(max = 16, message = "status 长度不能超过 16")
    private String status;

    @Size(max = 64, message = "traceId 长度不能超过 64")
    private String traceId;

    private Map<String, Object> input;

    private Map<String, Object> output;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime startedAt;

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss")
    private LocalDateTime finishedAt;

    private Long durationMs;

    @Size(max = 1000, message = "errorMessage 长度不能超过 1000")
    private String errorMessage;

    @Valid
    private List<Step> steps;

    /**
     * 转换为内部节点明细；seq 缺失的节点由 Service 按数组顺序补齐。
     */
    public List<PythonChatStep> toSteps() {
        if (steps == null || steps.isEmpty()) {
            return List.of();
        }
        List<PythonChatStep> result = new ArrayList<>();
        for (Step step : steps) {
            if (step == null) {
                continue;
            }
            result.add(new PythonChatStep(step.getNodeName(), step.getNodeType(), step.getSeq(),
                    step.getStatus(), step.getDurationMs(), step.getTokenUsage()));
        }
        return result;
    }

    public String getRunNo() {
        return runNo;
    }

    public void setRunNo(String runNo) {
        this.runNo = runNo;
    }

    public String getWorkflowCode() {
        return workflowCode;
    }

    public void setWorkflowCode(String workflowCode) {
        this.workflowCode = workflowCode;
    }

    public Integer getWorkflowVersion() {
        return workflowVersion;
    }

    public void setWorkflowVersion(Integer workflowVersion) {
        this.workflowVersion = workflowVersion;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getTraceId() {
        return traceId;
    }

    public void setTraceId(String traceId) {
        this.traceId = traceId;
    }

    public Map<String, Object> getInput() {
        return input;
    }

    public void setInput(Map<String, Object> input) {
        this.input = input;
    }

    public Map<String, Object> getOutput() {
        return output;
    }

    public void setOutput(Map<String, Object> output) {
        this.output = output;
    }

    public LocalDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(LocalDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public LocalDateTime getFinishedAt() {
        return finishedAt;
    }

    public void setFinishedAt(LocalDateTime finishedAt) {
        this.finishedAt = finishedAt;
    }

    public Long getDurationMs() {
        return durationMs;
    }

    public void setDurationMs(Long durationMs) {
        this.durationMs = durationMs;
    }

    public String getErrorMessage() {
        return errorMessage;
    }

    public void setErrorMessage(String errorMessage) {
        this.errorMessage = errorMessage;
    }

    public List<Step> getSteps() {
        return steps;
    }

    public void setSteps(List<Step> steps) {
        this.steps = steps;
    }

    /**
     * 节点回写明细：不包含提示词与节点输入正文。
     */
    public static class Step {

        @NotBlank(message = "nodeName 不能为空")
        @Size(max = 64, message = "nodeName 长度不能超过 64")
        private String nodeName;

        @Size(max = 32, message = "nodeType 长度不能超过 32")
        private String nodeType;

        private Integer seq;

        @Size(max = 16, message = "status 长度不能超过 16")
        private String status;

        private Long durationMs;

        private Integer tokenUsage;

        public String getNodeName() {
            return nodeName;
        }

        public void setNodeName(String nodeName) {
            this.nodeName = nodeName;
        }

        public String getNodeType() {
            return nodeType;
        }

        public void setNodeType(String nodeType) {
            this.nodeType = nodeType;
        }

        public Integer getSeq() {
            return seq;
        }

        public void setSeq(Integer seq) {
            this.seq = seq;
        }

        public String getStatus() {
            return status;
        }

        public void setStatus(String status) {
            this.status = status;
        }

        public Long getDurationMs() {
            return durationMs;
        }

        public void setDurationMs(Long durationMs) {
            this.durationMs = durationMs;
        }

        public Integer getTokenUsage() {
            return tokenUsage;
        }

        public void setTokenUsage(Integer tokenUsage) {
            this.tokenUsage = tokenUsage;
        }
    }
}
