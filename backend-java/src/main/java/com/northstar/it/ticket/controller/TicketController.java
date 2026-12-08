package com.northstar.it.ticket.controller;

import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.api.Result;
import com.northstar.it.system.audit.AuditLog;
import com.northstar.it.ticket.dto.TicketCommentRequest;
import com.northstar.it.ticket.dto.TicketCreateRequest;
import com.northstar.it.ticket.dto.TicketQuery;
import com.northstar.it.ticket.dto.TicketUpdateRequest;
import com.northstar.it.ticket.service.TicketAttachmentService;
import com.northstar.it.ticket.service.TicketCommentService;
import com.northstar.it.ticket.service.TicketService;
import com.northstar.it.ticket.vo.AssigneeVO;
import com.northstar.it.ticket.vo.TicketCommentVO;
import com.northstar.it.ticket.vo.TicketDetailVO;
import com.northstar.it.ticket.vo.TicketHistoryVO;
import com.northstar.it.ticket.vo.TicketListItemVO;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@Tag(name = "工单")
@RestController
@RequestMapping("/api/v1/tickets")
public class TicketController {

    private final TicketService ticketService;
    private final TicketCommentService commentService;
    private final TicketAttachmentService attachmentService;

    public TicketController(TicketService ticketService, TicketCommentService commentService,
            TicketAttachmentService attachmentService) {
        this.ticketService = ticketService;
        this.commentService = commentService;
        this.attachmentService = attachmentService;
    }

    @Operation(summary = "创建工单")
    @AuditLog(action = "TICKET_CREATE", resourceType = "TICKET")
    @PreAuthorize("hasAuthority('ticket:create')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Result<TicketDetailVO> create(@Valid @RequestBody TicketCreateRequest request) {
        return Result.success(ticketService.create(request));
    }

    @Operation(summary = "工单分页")
    @PreAuthorize("hasAuthority('ticket:read')")
    @GetMapping
    public Result<PageResult<TicketListItemVO>> page(@ModelAttribute TicketQuery query) {
        return Result.success(ticketService.page(query));
    }

    @Operation(summary = "可选处理人")
    @PreAuthorize("hasAuthority('ticket:assign')")
    @GetMapping("/assignees")
    public Result<List<AssigneeVO>> assignees() {
        return Result.success(ticketService.assignees());
    }

    @Operation(summary = "工单详情")
    @PreAuthorize("hasAuthority('ticket:read')")
    @GetMapping("/{id}")
    public Result<TicketDetailVO> detail(@PathVariable Long id) {
        return Result.success(ticketService.detail(id));
    }

    @Operation(summary = "编辑工单")
    @AuditLog(action = "TICKET_EDIT", resourceType = "TICKET")
    @PreAuthorize("hasAnyAuthority('ticket:update', 'ticket:priority:update')")
    @PutMapping("/{id}")
    public Result<Void> update(@PathVariable Long id, @Valid @RequestBody TicketUpdateRequest request) {
        ticketService.update(id, request);
        return Result.success();
    }

    @Operation(summary = "操作历史")
    @PreAuthorize("hasAuthority('ticket:read')")
    @GetMapping("/{id}/history")
    public Result<PageResult<TicketHistoryVO>> history(@PathVariable Long id,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "50") long pageSize,
            @RequestParam(defaultValue = "asc") String sortOrder) {
        return Result.success(ticketService.history(id, pageNum, pageSize, sortOrder));
    }

    @Operation(summary = "评论列表")
    @PreAuthorize("hasAuthority('ticket:read')")
    @GetMapping("/{id}/comments")
    public Result<PageResult<TicketCommentVO>> comments(@PathVariable Long id,
            @RequestParam(defaultValue = "false") boolean includeInternal,
            @RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "20") long pageSize) {
        return Result.success(commentService.page(id, includeInternal, pageNum, pageSize));
    }

    @Operation(summary = "发表评论")
    @AuditLog(action = "TICKET_COMMENT_CREATE", resourceType = "TICKET")
    @PreAuthorize("hasAuthority('ticket:comment')")
    @PostMapping("/{id}/comments")
    public Result<TicketCommentVO> addComment(@PathVariable Long id,
            @Valid @RequestBody TicketCommentRequest request) {
        return Result.success(commentService.create(id, request));
    }

    @Operation(summary = "删除评论")
    @AuditLog(action = "TICKET_COMMENT_DELETE", resourceType = "TICKET")
    @PreAuthorize("hasAuthority('ticket:comment')")
    @DeleteMapping("/comments/{commentId}")
    public Result<Void> deleteComment(@PathVariable Long commentId) {
        commentService.delete(commentId);
        return Result.success();
    }

    @Operation(summary = "上传工单附件")
    @AuditLog(action = "TICKET_ATTACHMENT_UPLOAD", resourceType = "TICKET")
    @PreAuthorize("hasAuthority('ticket:attachment')")
    @PostMapping("/{id}/attachments")
    @ResponseStatus(HttpStatus.CREATED)
    public Result<TicketDetailVO.Attachment> uploadAttachment(@PathVariable Long id,
            @RequestParam("file") MultipartFile file) {
        return Result.success(attachmentService.upload(id, file));
    }

    @Operation(summary = "下载工单附件")
    @PreAuthorize("hasAuthority('ticket:read')")
    @GetMapping("/attachments/{attachmentId}/download")
    public ResponseEntity<Resource> downloadAttachment(@PathVariable Long attachmentId) {
        TicketAttachmentService.AttachmentFile file = attachmentService.download(attachmentId);
        ContentDisposition disposition = ContentDisposition.attachment()
                .filename(file.fileName(), StandardCharsets.UTF_8)
                .build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .header(HttpHeaders.CONTENT_TYPE, file.contentType())
                .contentLength(file.fileSize())
                .body(new FileSystemResource(file.path()));
    }

    @Operation(summary = "删除工单附件")
    @AuditLog(action = "TICKET_ATTACHMENT_DELETE", resourceType = "TICKET")
    @PreAuthorize("hasAuthority('ticket:attachment')")
    @DeleteMapping("/attachments/{attachmentId}")
    public Result<Void> deleteAttachment(@PathVariable Long attachmentId) {
        attachmentService.delete(attachmentId);
        return Result.success();
    }
}
