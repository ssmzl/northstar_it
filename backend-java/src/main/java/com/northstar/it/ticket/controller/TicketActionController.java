package com.northstar.it.ticket.controller;

import com.northstar.it.common.api.Result;
import com.northstar.it.system.audit.AuditLog;
import com.northstar.it.ticket.dto.TicketAssignRequest;
import com.northstar.it.ticket.dto.TicketCloseRequest;
import com.northstar.it.ticket.dto.TicketConfirmRequest;
import com.northstar.it.ticket.dto.TicketReasonRequest;
import com.northstar.it.ticket.dto.TicketResolveRequest;
import com.northstar.it.ticket.dto.TicketVersionRequest;
import com.northstar.it.ticket.service.TicketTransitionService;
import com.northstar.it.ticket.vo.TicketDetailVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 状态动作接口：不提供通用 status 更新入口，避免绕过状态机与守卫条件。
 */
@Tag(name = "工单流转")
@RestController
@RequestMapping("/api/v1/tickets")
public class TicketActionController {

    private final TicketTransitionService transitionService;

    public TicketActionController(TicketTransitionService transitionService) {
        this.transitionService = transitionService;
    }

    @Operation(summary = "分派/改派")
    @AuditLog(action = "TICKET_ASSIGN", resourceType = "TICKET")
    @PreAuthorize("hasAuthority('ticket:assign')")
    @PostMapping("/{id}/assign")
    public Result<TicketDetailVO> assign(@PathVariable Long id,
            @Valid @RequestBody TicketAssignRequest request) {
        return Result.success(transitionService.assign(id, request));
    }

    @Operation(summary = "领取")
    @AuditLog(action = "TICKET_CLAIM", resourceType = "TICKET")
    @PreAuthorize("hasAuthority('ticket:read:pool') and hasAuthority('ticket:accept')")
    @PostMapping("/{id}/claim")
    public Result<TicketDetailVO> claim(@PathVariable Long id,
            @RequestBody(required = false) TicketVersionRequest request) {
        return Result.success(transitionService.claim(id, request));
    }

    @Operation(summary = "受理")
    @AuditLog(action = "TICKET_START", resourceType = "TICKET")
    @PreAuthorize("hasAuthority('ticket:accept')")
    @PostMapping("/{id}/start")
    public Result<TicketDetailVO> start(@PathVariable Long id,
            @RequestBody(required = false) TicketVersionRequest request) {
        return Result.success(transitionService.start(id, request));
    }

    @Operation(summary = "提交解决")
    @AuditLog(action = "TICKET_RESOLVE", resourceType = "TICKET")
    @PreAuthorize("hasAuthority('ticket:resolve')")
    @PostMapping("/{id}/resolve")
    public Result<TicketDetailVO> resolve(@PathVariable Long id,
            @Valid @RequestBody TicketResolveRequest request) {
        return Result.success(transitionService.resolve(id, request));
    }

    @Operation(summary = "申请人确认解决")
    @AuditLog(action = "TICKET_CONFIRM", resourceType = "TICKET")
    @PreAuthorize("hasAuthority('ticket:confirm')")
    @PostMapping("/{id}/confirm")
    public Result<TicketDetailVO> confirm(@PathVariable Long id,
            @Valid @RequestBody TicketConfirmRequest request) {
        return Result.success(transitionService.confirm(id, request));
    }

    @Operation(summary = "重新打开")
    @AuditLog(action = "TICKET_REOPEN", resourceType = "TICKET")
    @PreAuthorize("hasAuthority('ticket:reopen')")
    @PostMapping("/{id}/reopen")
    public Result<TicketDetailVO> reopen(@PathVariable Long id,
            @Valid @RequestBody TicketReasonRequest request) {
        return Result.success(transitionService.reopen(id, request));
    }

    @Operation(summary = "驳回")
    @AuditLog(action = "TICKET_REJECT", resourceType = "TICKET")
    @PreAuthorize("hasAuthority('ticket:reject')")
    @PostMapping("/{id}/reject")
    public Result<TicketDetailVO> reject(@PathVariable Long id,
            @Valid @RequestBody TicketReasonRequest request) {
        return Result.success(transitionService.reject(id, request));
    }

    @Operation(summary = "关闭")
    @AuditLog(action = "TICKET_CLOSE", resourceType = "TICKET")
    @PreAuthorize("hasAuthority('ticket:close')")
    @PostMapping("/{id}/close")
    public Result<TicketDetailVO> close(@PathVariable Long id,
            @Valid @RequestBody TicketCloseRequest request) {
        return Result.success(transitionService.close(id, request));
    }

    @Operation(summary = "申请人撤销")
    @AuditLog(action = "TICKET_CANCEL", resourceType = "TICKET")
    @PreAuthorize("hasAuthority('ticket:cancel')")
    @PostMapping("/{id}/cancel")
    public Result<TicketDetailVO> cancel(@PathVariable Long id,
            @Valid @RequestBody TicketReasonRequest request) {
        return Result.success(transitionService.cancel(id, request));
    }
}
