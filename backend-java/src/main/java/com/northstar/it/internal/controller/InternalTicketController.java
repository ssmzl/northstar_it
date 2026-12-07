package com.northstar.it.internal.controller;

import com.northstar.it.common.api.Result;
import com.northstar.it.internal.service.InternalTicketQueryService;
import com.northstar.it.internal.vo.InternalTicketCommentVO;
import com.northstar.it.internal.vo.InternalTicketHistoryVO;
import com.northstar.it.internal.vo.InternalTicketSummaryVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部工单只读接口：权限与数据范围由 Service 按 X-Actor-User-Id 重新判定，不使用 @PreAuthorize。
 */
@Tag(name = "内部接口", description = "Python → Java 内部只读接口，需 X-Internal-Token")
@RestController
@RequestMapping("/internal/v1/tickets")
public class InternalTicketController {

    private final InternalTicketQueryService queryService;

    public InternalTicketController(InternalTicketQueryService queryService) {
        this.queryService = queryService;
    }

    @Operation(summary = "工单摘要")
    @GetMapping("/{ticketId}")
    public Result<InternalTicketSummaryVO> summary(@PathVariable Long ticketId) {
        return Result.success(queryService.summary(ticketId));
    }

    @Operation(summary = "工单历史")
    @GetMapping("/{ticketId}/history")
    public Result<List<InternalTicketHistoryVO>> history(@PathVariable Long ticketId,
            @RequestParam(defaultValue = "20") int limit) {
        return Result.success(queryService.history(ticketId, limit));
    }

    @Operation(summary = "工单评论")
    @GetMapping("/{ticketId}/comments")
    public Result<List<InternalTicketCommentVO>> comments(@PathVariable Long ticketId,
            @RequestParam(defaultValue = "false") boolean includeInternal) {
        return Result.success(queryService.comments(ticketId, includeInternal));
    }
}
