package com.northstar.it.internal.controller;

import com.northstar.it.agent.dto.AgentRunCallbackRequest;
import com.northstar.it.agent.service.AgentRunService;
import com.northstar.it.common.api.Result;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部工作流运行回写：由 InternalTokenFilter 保护路径与身份，不使用 JWT 与 @PreAuthorize。
 * 按 runNo 幂等，未知 runNo 由 Service 抛出 40401。
 */
@Tag(name = "内部接口", description = "Python → Java 内部接口，需 X-Internal-Token")
@RestController
@RequestMapping("/internal/v1/agent")
public class InternalAgentController {

    private final AgentRunService agentRunService;

    public InternalAgentController(AgentRunService agentRunService) {
        this.agentRunService = agentRunService;
    }

    @Operation(summary = "工作流运行与节点回写")
    @PostMapping("/runs")
    public Result<Void> callback(@Valid @RequestBody AgentRunCallbackRequest request) {
        agentRunService.completeRun(request.getRunNo(), request.getStatus(), request.getOutput(),
                request.getErrorMessage(), request.getDurationMs(), request.toSteps());
        return Result.success();
    }
}
