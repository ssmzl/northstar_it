package com.northstar.it.system.user.controller;

import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.api.Result;
import com.northstar.it.system.audit.AuditLog;
import com.northstar.it.system.user.dto.UserCreateRequest;
import com.northstar.it.system.user.dto.UserQuery;
import com.northstar.it.system.user.dto.UserRoleRequest;
import com.northstar.it.system.user.dto.UserStatusRequest;
import com.northstar.it.system.user.dto.UserUpdateRequest;
import com.northstar.it.system.user.service.UserService;
import com.northstar.it.system.user.vo.PasswordResetVO;
import com.northstar.it.system.user.vo.UserVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "用户管理")
@RestController
@RequestMapping("/api/v1/system/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @Operation(summary = "用户分页")
    @PreAuthorize("hasAuthority('system:user:manage')")
    @GetMapping
    public Result<PageResult<UserVO>> page(@ModelAttribute UserQuery query) {
        return Result.success(userService.page(query));
    }

    @Operation(summary = "创建用户")
    @AuditLog(action = "USER_CREATE", resourceType = "USER")
    @PreAuthorize("hasAuthority('system:user:manage')")
    @PostMapping
    public Result<UserVO> create(@Valid @RequestBody UserCreateRequest request) {
        return Result.success(userService.create(request));
    }

    @Operation(summary = "用户详情")
    @PreAuthorize("hasAuthority('system:user:manage')")
    @GetMapping("/{id}")
    public Result<UserVO> detail(@PathVariable Long id) {
        return Result.success(userService.detail(id));
    }

    @Operation(summary = "修改用户")
    @AuditLog(action = "USER_UPDATE", resourceType = "USER")
    @PreAuthorize("hasAuthority('system:user:manage')")
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @Valid @RequestBody UserUpdateRequest request) {
        userService.update(id, request);
        return Result.success();
    }

    @Operation(summary = "启用/禁用用户")
    @AuditLog(action = "USER_STATUS_UPDATE", resourceType = "USER")
    @PreAuthorize("hasAuthority('system:user:manage')")
    @PutMapping("/{id}/status")
    public Result<Void> updateStatus(@PathVariable Long id, @Valid @RequestBody UserStatusRequest request) {
        userService.updateStatus(id, request.getStatus());
        return Result.success();
    }

    @Operation(summary = "设置用户角色")
    @AuditLog(action = "USER_ROLE_UPDATE", resourceType = "USER")
    @PreAuthorize("hasAuthority('system:user:manage')")
    @PutMapping("/{id}/roles")
    public Result<Void> updateRoles(@PathVariable Long id, @Valid @RequestBody UserRoleRequest request) {
        userService.updateRoles(id, request.getRoleIds());
        return Result.success();
    }

    @Operation(summary = "重置密码")
    @AuditLog(action = "USER_PASSWORD_RESET", resourceType = "USER")
    @PreAuthorize("hasAuthority('system:user:manage')")
    @PostMapping("/{id}/reset-password")
    public Result<PasswordResetVO> resetPassword(@PathVariable Long id) {
        return Result.success(userService.resetPassword(id));
    }

    @Operation(summary = "删除用户")
    @AuditLog(action = "USER_DELETE", resourceType = "USER")
    @PreAuthorize("hasAuthority('system:user:manage')")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        userService.delete(id);
        return Result.success();
    }
}
