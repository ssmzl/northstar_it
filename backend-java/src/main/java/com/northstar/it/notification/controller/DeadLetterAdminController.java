package com.northstar.it.notification.controller;

import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.api.Result;
import com.northstar.it.notification.dto.DeadLetterQuery;
import com.northstar.it.notification.service.DeadLetterMessageService;
import com.northstar.it.notification.vo.DeadLetterMessageVO;
import com.northstar.it.system.audit.AuditLog;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 死信消息管理端：查看、重放、忽略。重放属于高风险操作，需要 system:mq:manage。
 */
@Tag(name = "死信消息管理")
@RestController
@RequestMapping("/api/v1/system/mq/dead-letters")
@PreAuthorize("hasAuthority('system:mq:manage')")
public class DeadLetterAdminController {

    private final DeadLetterMessageService deadLetterMessageService;

    public DeadLetterAdminController(DeadLetterMessageService deadLetterMessageService) {
        this.deadLetterMessageService = deadLetterMessageService;
    }

    @Operation(summary = "死信消息分页")
    @GetMapping
    public Result<PageResult<DeadLetterMessageVO>> page(@ModelAttribute DeadLetterQuery query) {
        return Result.success(deadLetterMessageService.page(query));
    }

    @Operation(summary = "重放死信消息")
    @AuditLog(action = "MQ_DEAD_LETTER_REPLAY", resourceType = "DEAD_LETTER")
    @PostMapping("/{id}/replay")
    public Result<DeadLetterMessageVO> replay(@PathVariable Long id) {
        return Result.success(deadLetterMessageService.replay(id));
    }

    @Operation(summary = "忽略死信消息")
    @AuditLog(action = "MQ_DEAD_LETTER_IGNORE", resourceType = "DEAD_LETTER")
    @PostMapping("/{id}/ignore")
    public Result<DeadLetterMessageVO> ignore(@PathVariable Long id) {
        return Result.success(deadLetterMessageService.ignore(id));
    }
}
