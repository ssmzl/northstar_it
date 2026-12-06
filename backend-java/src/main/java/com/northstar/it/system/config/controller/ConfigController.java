package com.northstar.it.system.config.controller;

import com.northstar.it.common.api.Result;
import com.northstar.it.system.audit.AuditLog;
import com.northstar.it.system.config.dto.ConfigUpdateRequest;
import com.northstar.it.system.config.service.ConfigService;
import com.northstar.it.system.config.vo.ConfigVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "系统配置")
@RestController
@RequestMapping("/api/v1/system/configs")
public class ConfigController {

    private final ConfigService configService;

    public ConfigController(ConfigService configService) {
        this.configService = configService;
    }

    @Operation(summary = "配置列表")
    @PreAuthorize("hasAuthority('system:config:manage')")
    @GetMapping
    public Result<List<ConfigVO>> list() {
        return Result.success(configService.list());
    }

    @Operation(summary = "批量更新配置")
    @AuditLog(action = "CONFIG_UPDATE", resourceType = "CONFIG")
    @PreAuthorize("hasAuthority('system:config:manage')")
    @PutMapping
    public Result<Void> update(@Valid @RequestBody ConfigUpdateRequest request) {
        configService.update(request);
        return Result.success();
    }
}
