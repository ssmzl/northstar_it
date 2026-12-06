package com.northstar.it.system.permission.controller;

import com.northstar.it.common.api.Result;
import com.northstar.it.system.permission.service.PermissionQueryService;
import com.northstar.it.system.permission.vo.PermissionNodeVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "权限点")
@RestController
@RequestMapping("/api/v1/system/permissions")
public class PermissionController {

    private final PermissionQueryService permissionQueryService;

    public PermissionController(PermissionQueryService permissionQueryService) {
        this.permissionQueryService = permissionQueryService;
    }

    @Operation(summary = "权限树")
    @PreAuthorize("hasAuthority('system:permission:read')")
    @GetMapping("/tree")
    public Result<List<PermissionNodeVO>> tree() {
        return Result.success(permissionQueryService.tree());
    }
}
