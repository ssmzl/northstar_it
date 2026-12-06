package com.northstar.it.system.department.controller;

import com.northstar.it.common.api.Result;
import com.northstar.it.system.audit.AuditLog;
import com.northstar.it.system.department.dto.DepartmentCreateRequest;
import com.northstar.it.system.department.dto.DepartmentUpdateRequest;
import com.northstar.it.system.department.service.DepartmentService;
import com.northstar.it.system.department.vo.DepartmentNodeVO;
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
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "部门管理")
@RestController
@RequestMapping("/api/v1/system/departments")
public class DepartmentController {

    private final DepartmentService departmentService;

    public DepartmentController(DepartmentService departmentService) {
        this.departmentService = departmentService;
    }

    @Operation(summary = "部门树")
    @PreAuthorize("isAuthenticated()")
    @GetMapping("/tree")
    public Result<List<DepartmentNodeVO>> tree() {
        return Result.success(departmentService.tree());
    }

    @Operation(summary = "创建部门")
    @AuditLog(action = "DEPARTMENT_CREATE", resourceType = "DEPARTMENT")
    @PreAuthorize("hasAuthority('system:department:manage')")
    @PostMapping
    public Result<DepartmentNodeVO> create(@Valid @RequestBody DepartmentCreateRequest request) {
        return Result.success(departmentService.create(request));
    }

    @Operation(summary = "修改部门")
    @AuditLog(action = "DEPARTMENT_UPDATE", resourceType = "DEPARTMENT")
    @PreAuthorize("hasAuthority('system:department:manage')")
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @Valid @RequestBody DepartmentUpdateRequest request) {
        departmentService.update(id, request);
        return Result.success();
    }

    @Operation(summary = "删除部门")
    @AuditLog(action = "DEPARTMENT_DELETE", resourceType = "DEPARTMENT")
    @PreAuthorize("hasAuthority('system:department:manage')")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        departmentService.delete(id);
        return Result.success();
    }
}
