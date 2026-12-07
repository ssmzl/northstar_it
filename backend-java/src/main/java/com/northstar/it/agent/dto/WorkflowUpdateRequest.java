package com.northstar.it.agent.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;

/**
 * 更新工作流请求：只允许修改名称、描述、超时与重试上限，图结构与编码不可变。
 */
public class WorkflowUpdateRequest {

    @Size(max = 128, message = "name 长度不能超过 128")
    private String name;

    @Size(max = 500, message = "description 长度不能超过 500")
    private String description;

    @Min(value = 10, message = "timeoutSeconds 不能小于 10")
    @Max(value = 600, message = "timeoutSeconds 不能大于 600")
    private Integer timeoutSeconds;

    @Min(value = 0, message = "maxRetries 不能小于 0")
    @Max(value = 3, message = "maxRetries 不能大于 3")
    private Integer maxRetries;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public Integer getTimeoutSeconds() {
        return timeoutSeconds;
    }

    public void setTimeoutSeconds(Integer timeoutSeconds) {
        this.timeoutSeconds = timeoutSeconds;
    }

    public Integer getMaxRetries() {
        return maxRetries;
    }

    public void setMaxRetries(Integer maxRetries) {
        this.maxRetries = maxRetries;
    }
}
