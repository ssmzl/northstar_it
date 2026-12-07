package com.northstar.it.agent.controller;

import com.northstar.it.agent.dto.WorkflowCreateRequest;
import com.northstar.it.agent.dto.WorkflowStatusRequest;
import com.northstar.it.agent.dto.WorkflowUpdateRequest;
import com.northstar.it.agent.service.AgentWorkflowService;
import com.northstar.it.agent.vo.WorkflowDetailVO;
import com.northstar.it.agent.vo.WorkflowVO;
import com.northstar.it.common.api.Result;
import com.northstar.it.system.audit.AuditLog;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Agent 工作流")
@RestController
@RequestMapping("/api/v1/agent/workflows")
public class AgentWorkflowController {

    private final AgentWorkflowService workflowService;

    public AgentWorkflowController(AgentWorkflowService workflowService) {
        this.workflowService = workflowService;
    }

    @Operation(summary = "工作流列表")
    @PreAuthorize("hasAuthority('agent:workflow:read')")
    @GetMapping
    public Result<List<WorkflowVO>> list() {
        return Result.success(workflowService.list());
    }

    @Operation(summary = "工作流详情（含图结构）")
    @PreAuthorize("hasAuthority('agent:workflow:read')")
    @GetMapping("/{id}")
    public Result<WorkflowDetailVO> detail(@PathVariable Long id) {
        return Result.success(workflowService.detail(id));
    }

    @Operation(summary = "创建工作流（内置模板）")
    @AuditLog(action = "AGENT_WORKFLOW_CREATE", resourceType = "AGENT_WORKFLOW")
    @PreAuthorize("hasAuthority('agent:workflow:manage')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Result<WorkflowVO> create(@Valid @RequestBody WorkflowCreateRequest request) {
        return Result.success(workflowService.create(request));
    }

    @Operation(summary = "修改工作流")
    @AuditLog(action = "AGENT_WORKFLOW_UPDATE", resourceType = "AGENT_WORKFLOW")
    @PreAuthorize("hasAuthority('agent:workflow:manage')")
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id,
            @Valid @RequestBody WorkflowUpdateRequest request) {
        workflowService.update(id, request);
        return Result.success();
    }

    @Operation(summary = "发布或停用工作流")
    @AuditLog(action = "AGENT_WORKFLOW_STATUS", resourceType = "AGENT_WORKFLOW")
    @PreAuthorize("hasAuthority('agent:workflow:manage')")
    @PutMapping("/{id}/status")
    public Result<Void> changeStatus(@PathVariable Long id,
            @Valid @RequestBody WorkflowStatusRequest request) {
        workflowService.changeStatus(id, request);
        return Result.success();
    }
}
