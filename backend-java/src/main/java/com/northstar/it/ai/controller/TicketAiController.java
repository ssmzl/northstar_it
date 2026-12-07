package com.northstar.it.ai.controller;

import com.northstar.it.ai.service.TicketAiService;
import com.northstar.it.ai.vo.AiTaskVO;
import com.northstar.it.ai.vo.SuggestionVO;
import com.northstar.it.common.api.Result;
import com.northstar.it.system.audit.AuditLog;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 工单 AI 建议接口：分析与采纳均为异步/显式动作，采纳前不得修改工单。
 */
@Tag(name = "工单 AI")
@RestController
@RequestMapping("/api/v1/tickets")
public class TicketAiController {

    private final TicketAiService ticketAiService;

    public TicketAiController(TicketAiService ticketAiService) {
        this.ticketAiService = ticketAiService;
    }

    @Operation(summary = "提交工单 AI 分析")
    @AuditLog(action = "TICKET_AI_ANALYZE", resourceType = "TICKET")
    @PreAuthorize("hasAuthority('ticket:ai:analyze')")
    @PostMapping("/{id}/ai/analyze")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Result<AiTaskVO> analyze(@PathVariable Long id) {
        return Result.success(ticketAiService.analyze(id));
    }

    @Operation(summary = "工单 AI 建议列表")
    @PreAuthorize("hasAuthority('ticket:read')")
    @GetMapping("/{id}/ai/suggestions")
    public Result<List<SuggestionVO>> suggestions(@PathVariable Long id) {
        return Result.success(ticketAiService.suggestions(id));
    }

    @Operation(summary = "采纳工单 AI 建议")
    @AuditLog(action = "TICKET_AI_ADOPT", resourceType = "TICKET")
    @PreAuthorize("hasAuthority('ticket:ai:adopt')")
    @PostMapping("/{id}/ai/suggestions/{suggestionId}/adopt")
    public Result<SuggestionVO> adopt(@PathVariable Long id, @PathVariable Long suggestionId) {
        return Result.success(ticketAiService.adopt(id, suggestionId));
    }
}
