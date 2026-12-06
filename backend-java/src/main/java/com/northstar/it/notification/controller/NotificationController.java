package com.northstar.it.notification.controller;

import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.api.Result;
import com.northstar.it.common.security.SecurityUtils;
import com.northstar.it.notification.service.NotificationService;
import com.northstar.it.notification.vo.NotificationVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Map;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "站内通知")
@RestController
@RequestMapping("/api/v1/notifications")
@PreAuthorize("hasAuthority('notification:read')")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @Operation(summary = "本人通知分页")
    @GetMapping
    public Result<PageResult<NotificationVO>> page(@RequestParam(defaultValue = "false") boolean unreadOnly,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "20") long pageSize) {
        return Result.success(notificationService.page(SecurityUtils.currentUserId(), unreadOnly, pageNum, pageSize));
    }

    @Operation(summary = "未读数")
    @GetMapping("/unread-count")
    public Result<Map<String, Long>> unreadCount() {
        return Result.success(Map.of("count", notificationService.unreadCount(SecurityUtils.currentUserId())));
    }

    @Operation(summary = "标记已读")
    @PostMapping("/{id}/read")
    public Result<Void> markRead(@PathVariable Long id) {
        notificationService.markRead(id, SecurityUtils.currentUserId());
        return Result.success();
    }

    @Operation(summary = "全部已读")
    @PostMapping("/read-all")
    public Result<Void> markAllRead() {
        notificationService.markAllRead(SecurityUtils.currentUserId());
        return Result.success();
    }
}
