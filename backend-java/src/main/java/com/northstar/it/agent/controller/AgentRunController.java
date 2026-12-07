package com.northstar.it.agent.controller;

import com.northstar.it.agent.dto.RunQuery;
import com.northstar.it.agent.dto.RunTriggerRequest;
import com.northstar.it.agent.service.AgentRunService;
import com.northstar.it.agent.vo.RunDetailVO;
import com.northstar.it.agent.vo.RunListItemVO;
import com.northstar.it.agent.vo.RunStepVO;
import com.northstar.it.agent.vo.RunTriggerVO;
import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.api.Result;
import com.northstar.it.system.audit.AuditLog;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Agent 运行记录")
@RestController
@RequestMapping("/api/v1/agent")
public class AgentRunController {

    private final AgentRunService agentRunService;

    public AgentRunController(AgentRunService agentRunService) {
        this.agentRunService = agentRunService;
    }

    @Operation(summary = "触发工作流运行")
    @AuditLog(action = "AGENT_RUN_TRIGGER", resourceType = "AGENT_WORKFLOW")
    @PreAuthorize("hasAuthority('agent:run:execute')")
    @PostMapping("/workflows/{id}/run")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Result<RunTriggerVO> run(@PathVariable Long id,
            @Valid @RequestBody RunTriggerRequest request) {
        return Result.success(new RunTriggerVO(agentRunService.trigger(id, request)));
    }

    @Operation(summary = "运行记录分页")
    @PreAuthorize("hasAuthority('agent:workflow:read')")
    @GetMapping("/runs")
    public Result<PageResult<RunListItemVO>> page(@ModelAttribute RunQuery query) {
        return Result.success(agentRunService.page(query));
    }

    @Operation(summary = "运行详情")
    @PreAuthorize("hasAuthority('agent:workflow:read')")
    @GetMapping("/runs/{runNo}")
    public Result<RunDetailVO> detail(@PathVariable String runNo) {
        return Result.success(agentRunService.detail(runNo));
    }

    @Operation(summary = "运行节点明细")
    @PreAuthorize("hasAuthority('agent:workflow:read')")
    @GetMapping("/runs/{runNo}/steps")
    public Result<List<RunStepVO>> steps(@PathVariable String runNo) {
        return Result.success(agentRunService.steps(runNo));
    }
}
