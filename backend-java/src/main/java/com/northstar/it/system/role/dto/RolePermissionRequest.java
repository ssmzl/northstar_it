package com.northstar.it.system.role.dto;

import jakarta.validation.constraints.NotNull;
import java.util.List;

public class RolePermissionRequest {

    @NotNull(message = "权限列表不能为空")
    private List<Long> permissionIds;

    public List<Long> getPermissionIds() {
        return permissionIds;
    }

    public void setPermissionIds(List<Long> permissionIds) {
        this.permissionIds = permissionIds;
    }
}
