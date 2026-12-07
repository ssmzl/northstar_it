package com.northstar.it.agent.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 创建工作流请求：首版只允许从内置模板（CHAT / TRIAGE）复制图结构。
 */
public class WorkflowCreateRequest {

    @NotBlank(message = "code 不能为空")
    @Pattern(regexp = "^[a-z][a-z0-9_]{2,63}$", message = "code 需以小写字母开头，仅含小写字母、数字与下划线，长度 3-64")
    private String code;

    @NotBlank(message = "name 不能为空")
    @Size(max = 128, message = "name 长度不能超过 128")
    private String name;

    @Size(max = 500, message = "description 长度不能超过 500")
    private String description;

    @NotBlank(message = "template 不能为空")
    @Pattern(regexp = "(?i)^(CHAT|TRIAGE)$", message = "template 只能是 CHAT 或 TRIAGE")
    private String template;

    public String getCode() {
        return code;
    }

    public void setCode(String code) {
        this.code = code;
    }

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

    public String getTemplate() {
        return template;
    }

    public void setTemplate(String template) {
        this.template = template;
    }
}
