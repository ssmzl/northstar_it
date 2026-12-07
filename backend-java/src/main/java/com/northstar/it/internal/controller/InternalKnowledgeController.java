package com.northstar.it.internal.controller;

import com.northstar.it.common.api.Result;
import com.northstar.it.knowledge.dto.KnowledgeParseResultRequest;
import com.northstar.it.knowledge.service.KnowledgeDocumentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 内部知识接口：Python 回写解析结果，由 InternalTokenFilter 鉴权，不使用 JWT 注解。
 */
@Tag(name = "内部接口", description = "Python → Java 内部回写接口，需 X-Internal-Token")
@RestController
@RequestMapping("/internal/v1/knowledge")
public class InternalKnowledgeController {

    private final KnowledgeDocumentService documentService;

    public InternalKnowledgeController(KnowledgeDocumentService documentService) {
        this.documentService = documentService;
    }

    @Operation(summary = "解析结果回写")
    @PostMapping("/documents/{documentId}/parse-result")
    public Result<Void> parseResult(@PathVariable Long documentId,
            @Valid @RequestBody KnowledgeParseResultRequest request) {
        documentService.applyParseResult(documentId, request);
        return Result.success();
    }
}
