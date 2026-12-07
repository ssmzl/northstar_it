package com.northstar.it.agent.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;

/**
 * 工作流状态变更请求：只允许发布（PUBLISHED）与停用（DISABLED）。
 */
public class WorkflowStatusRequest {

    @NotBlank(message = "status 不能为空")
    @Pattern(regexp = "(?i)^(PUBLISHED|DISABLED)$", message = "status 只能是 PUBLISHED 或 DISABLED")
    private String status;

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }
}
