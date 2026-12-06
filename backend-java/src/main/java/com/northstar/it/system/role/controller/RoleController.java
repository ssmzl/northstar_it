package com.northstar.it.system.role.controller;

import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.api.Result;
import com.northstar.it.system.audit.AuditLog;
import com.northstar.it.system.role.dto.RoleCreateRequest;
import com.northstar.it.system.role.dto.RolePermissionRequest;
import com.northstar.it.system.role.dto.RoleUpdateRequest;
import com.northstar.it.system.role.service.RoleService;
import com.northstar.it.system.role.vo.RoleVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "角色管理")
@RestController
@RequestMapping("/api/v1/system/roles")
public class RoleController {

    private final RoleService roleService;

    public RoleController(RoleService roleService) {
        this.roleService = roleService;
    }

    @Operation(summary = "角色分页")
    @PreAuthorize("hasAuthority('system:role:manage')")
    @GetMapping
    public Result<PageResult<RoleVO>> page(@RequestParam(required = false) String keyword,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "20") long pageSize) {
        return Result.success(roleService.page(keyword, pageNum, pageSize));
    }

    @Operation(summary = "启用角色列表")
    @PreAuthorize("hasAuthority('system:role:manage')")
    @GetMapping("/options")
    public Result<List<RoleVO>> options() {
        return Result.success(roleService.listEnabled());
    }

    @Operation(summary = "创建角色")
    @AuditLog(action = "ROLE_CREATE", resourceType = "ROLE")
    @PreAuthorize("hasAuthority('system:role:manage')")
    @PostMapping
    public Result<RoleVO> create(@Valid @RequestBody RoleCreateRequest request) {
        return Result.success(roleService.create(request));
    }

    @Operation(summary = "角色详情")
    @PreAuthorize("hasAuthority('system:role:manage')")
    @GetMapping("/{id}")
    public Result<RoleVO> detail(@PathVariable Long id) {
        return Result.success(roleService.detail(id));
    }

    @Operation(summary = "修改角色")
    @AuditLog(action = "ROLE_UPDATE", resourceType = "ROLE")
    @PreAuthorize("hasAuthority('system:role:manage')")
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @Valid @RequestBody RoleUpdateRequest request) {
        roleService.update(id, request);
        return Result.success();
    }

    @Operation(summary = "删除角色")
    @AuditLog(action = "ROLE_DELETE", resourceType = "ROLE")
    @PreAuthorize("hasAuthority('system:role:manage')")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        roleService.delete(id);
        return Result.success();
    }

    @Operation(summary = "设置角色权限")
    @AuditLog(action = "ROLE_PERMISSION_UPDATE", resourceType = "ROLE")
    @PreAuthorize("hasAuthority('system:role:manage')")
    @PutMapping("/{id}/permissions")
    public Result<Void> assignPermissions(@PathVariable Long id,
            @Valid @RequestBody RolePermissionRequest request) {
        roleService.assignPermissions(id, request.getPermissionIds());
        return Result.success();
    }
}
