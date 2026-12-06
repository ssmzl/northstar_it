package com.northstar.it.system.role.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public class RoleUpdateRequest {

    @NotBlank(message = "角色名称不能为空")
    @Size(max = 64, message = "角色名称长度不能超过 64")
    private String name;

    @Size(max = 255, message = "描述长度不能超过 255")
    private String description;

    @NotBlank(message = "数据范围不能为空")
    @Pattern(regexp = "ALL|DEPT|SELF", message = "数据范围只能是 ALL/DEPT/SELF")
    private String dataScope;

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

    public String getDataScope() {
        return dataScope;
    }

    public void setDataScope(String dataScope) {
        this.dataScope = dataScope;
    }
}
