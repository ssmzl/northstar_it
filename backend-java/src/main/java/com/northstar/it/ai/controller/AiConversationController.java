package com.northstar.it.ai.controller;

import com.northstar.it.ai.dto.ConversationCreateRequest;
import com.northstar.it.ai.dto.SendMessageRequest;
import com.northstar.it.ai.service.AiChatService;
import com.northstar.it.ai.service.AiChatStreamService;
import com.northstar.it.ai.service.AiConversationService;
import com.northstar.it.ai.vo.ConversationVO;
import com.northstar.it.ai.vo.MessagePageVO;
import com.northstar.it.ai.vo.SendMessageVO;
import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.api.Result;
import com.northstar.it.system.audit.AuditLog;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * AI 助手接口：只做参数绑定与权限声明，归属校验与业务规则在 Service 层。
 */
@Tag(name = "AI 助手")
@RestController
@RequestMapping("/api/v1/ai/conversations")
public class AiConversationController {

    private final AiConversationService conversationService;
    private final AiChatService chatService;
    private final AiChatStreamService chatStreamService;

    public AiConversationController(AiConversationService conversationService, AiChatService chatService,
            AiChatStreamService chatStreamService) {
        this.conversationService = conversationService;
        this.chatService = chatService;
        this.chatStreamService = chatStreamService;
    }

    @Operation(summary = "创建会话")
    @PreAuthorize("hasAuthority('ai:chat')")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Result<ConversationVO> create(@Valid @RequestBody ConversationCreateRequest request) {
        return Result.success(conversationService.create(request));
    }

    @Operation(summary = "本人会话分页")
    @PreAuthorize("hasAuthority('ai:conversation:read')")
    @GetMapping
    public Result<PageResult<ConversationVO>> page(@RequestParam(defaultValue = "1") long pageNum,
            @RequestParam(defaultValue = "20") long pageSize) {
        return Result.success(conversationService.page(pageNum, pageSize));
    }

    @Operation(summary = "会话详情")
    @PreAuthorize("hasAuthority('ai:conversation:read')")
    @GetMapping("/{id}")
    public Result<ConversationVO> detail(@PathVariable Long id) {
        return Result.success(conversationService.detail(id));
    }

    @Operation(summary = "删除会话")
    @AuditLog(action = "AI_CONVERSATION_DELETE", resourceType = "AI_CONVERSATION")
    @PreAuthorize("hasAuthority('ai:chat')")
    @DeleteMapping("/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        conversationService.delete(id);
        return Result.success();
    }

    @Operation(summary = "会话消息分页")
    @PreAuthorize("hasAuthority('ai:conversation:read')")
    @GetMapping("/{id}/messages")
    public Result<MessagePageVO> messages(@PathVariable Long id,
            @RequestParam(required = false) Long beforeId,
            @RequestParam(required = false) Integer pageSize) {
        return Result.success(conversationService.messages(id, beforeId, pageSize));
    }

    @Operation(summary = "发送消息并同步返回回答")
    @PreAuthorize("hasAuthority('ai:chat')")
    @PostMapping("/{id}/messages")
    public Result<SendMessageVO> sendMessage(@PathVariable Long id,
            @Valid @RequestBody SendMessageRequest request) {
        return Result.success(chatService.sendMessage(id, request));
    }

    @Operation(summary = "流式问答（SSE）")
    @PreAuthorize("hasAuthority('ai:chat')")
    @PostMapping(value = "/{id}/messages/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@PathVariable Long id, @Valid @RequestBody SendMessageRequest request) {
        return chatStreamService.stream(id, request);
    }
}
