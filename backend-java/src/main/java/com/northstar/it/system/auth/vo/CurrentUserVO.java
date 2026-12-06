package com.northstar.it.system.auth.vo;

import com.northstar.it.common.security.DataScope;
import java.util.List;
import java.util.Set;

/**
 * 当前用户信息：权限码与数据范围由服务端计算，前端只用于展示与路由控制。
 */
public class CurrentUserVO {

    private final Long id;
    private final String username;
    private final String realName;
    private final String avatarUrl;
    private final Department department;
    private final List<RoleItem> roles;
    private final Set<String> permissions;
    private final DataScope dataScope;

    public CurrentUserVO(Long id, String username, String realName, String avatarUrl, Department department,
            List<RoleItem> roles, Set<String> permissions, DataScope dataScope) {
        this.id = id;
        this.username = username;
        this.realName = realName;
        this.avatarUrl = avatarUrl;
        this.department = department;
        this.roles = roles;
        this.permissions = permissions;
        this.dataScope = dataScope;
    }

    public Long getId() {
        return id;
    }

    public String getUsername() {
        return username;
    }

    public String getRealName() {
        return realName;
    }

    public String getAvatarUrl() {
        return avatarUrl;
    }

    public Department getDepartment() {
        return department;
    }

    public List<RoleItem> getRoles() {
        return roles;
    }

    public Set<String> getPermissions() {
        return permissions;
    }

    public DataScope getDataScope() {
        return dataScope;
    }

    public record Department(Long id, String name) {
    }

    public record RoleItem(String code, String name) {
    }
}
