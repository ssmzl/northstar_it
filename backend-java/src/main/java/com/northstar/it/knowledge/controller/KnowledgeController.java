package com.northstar.it.knowledge.controller;

import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.api.Result;
import com.northstar.it.knowledge.dto.KnowledgeCategoryCreateRequest;
import com.northstar.it.knowledge.dto.KnowledgeCategoryUpdateRequest;
import com.northstar.it.knowledge.dto.KnowledgeDocumentEnabledRequest;
import com.northstar.it.knowledge.dto.KnowledgeDocumentQuery;
import com.northstar.it.knowledge.dto.KnowledgeDocumentUpdateRequest;
import com.northstar.it.knowledge.dto.KnowledgeSearchRequest;
import com.northstar.it.knowledge.service.KnowledgeCategoryService;
import com.northstar.it.knowledge.service.KnowledgeDocumentService;
import com.northstar.it.knowledge.service.KnowledgeSearchService;
import com.northstar.it.knowledge.vo.KnowledgeCategoryNodeVO;
import com.northstar.it.knowledge.vo.KnowledgeDocumentDetailVO;
import com.northstar.it.knowledge.vo.KnowledgeDocumentListItemVO;
import com.northstar.it.knowledge.vo.KnowledgeDocumentUploadVO;
import com.northstar.it.knowledge.vo.KnowledgeSearchResultVO;
import com.northstar.it.system.audit.AuditLog;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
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

/**
 * 知识库接口：只做参数绑定与权限声明，业务规则在 Service 层。
 */
@Tag(name = "知识库")
@RestController
@RequestMapping("/api/v1/knowledge")
public class KnowledgeController {

    private final KnowledgeCategoryService categoryService;
    private final KnowledgeDocumentService documentService;
    private final KnowledgeSearchService searchService;

    public KnowledgeController(KnowledgeCategoryService categoryService,
            KnowledgeDocumentService documentService, KnowledgeSearchService searchService) {
        this.categoryService = categoryService;
        this.documentService = documentService;
        this.searchService = searchService;
    }

    @Operation(summary = "知识分类树")
    @PreAuthorize("hasAuthority('knowledge:read')")
    @GetMapping("/categories/tree")
    public Result<List<KnowledgeCategoryNodeVO>> categoryTree() {
        return Result.success(categoryService.tree());
    }

    @Operation(summary = "创建知识分类")
    @AuditLog(action = "KNOWLEDGE_CATEGORY_CREATE", resourceType = "KNOWLEDGE_CATEGORY")
    @PreAuthorize("hasAuthority('knowledge:category:manage')")
    @PostMapping("/categories")
    public Result<KnowledgeCategoryNodeVO> createCategory(
            @Valid @RequestBody KnowledgeCategoryCreateRequest request) {
        return Result.success(categoryService.create(request));
    }

    @Operation(summary = "修改知识分类")
    @AuditLog(action = "KNOWLEDGE_CATEGORY_UPDATE", resourceType = "KNOWLEDGE_CATEGORY")
    @PreAuthorize("hasAuthority('knowledge:category:manage')")
    @PutMapping("/categories/{id}")
    public Result<Void> updateCategory(@PathVariable Long id,
            @Valid @RequestBody KnowledgeCategoryUpdateRequest request) {
        categoryService.update(id, request);
        return Result.success();
    }

    @Operation(summary = "删除知识分类")
    @AuditLog(action = "KNOWLEDGE_CATEGORY_DELETE", resourceType = "KNOWLEDGE_CATEGORY")
    @PreAuthorize("hasAuthority('knowledge:category:manage')")
    @DeleteMapping("/categories/{id}")
    public Result<Void> deleteCategory(@PathVariable Long id) {
        categoryService.delete(id);
        return Result.success();
    }

    @Operation(summary = "上传知识文档")
    @AuditLog(action = "KNOWLEDGE_DOCUMENT_UPLOAD", resourceType = "KNOWLEDGE_DOCUMENT")
    @PreAuthorize("hasAuthority('knowledge:document:manage')")
    @PostMapping("/documents")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public Result<KnowledgeDocumentUploadVO> upload(@RequestParam("file") MultipartFile file,
            @RequestParam("title") String title,
            @RequestParam(value = "categoryId", required = false) Long categoryId) {
        return Result.success(documentService.upload(file, title, categoryId));
    }

    @Operation(summary = "知识文档分页")
    @PreAuthorize("hasAuthority('knowledge:read')")
    @GetMapping("/documents")
    public Result<PageResult<KnowledgeDocumentListItemVO>> page(@ModelAttribute KnowledgeDocumentQuery query) {
        return Result.success(documentService.page(query));
    }

    @Operation(summary = "知识文档详情")
    @PreAuthorize("hasAuthority('knowledge:read')")
    @GetMapping("/documents/{id}")
    public Result<KnowledgeDocumentDetailVO> detail(@PathVariable Long id) {
        return Result.success(documentService.detail(id));
    }

    @Operation(summary = "修改知识文档")
    @AuditLog(action = "KNOWLEDGE_DOCUMENT_UPDATE", resourceType = "KNOWLEDGE_DOCUMENT")
    @PreAuthorize("hasAuthority('knowledge:document:manage')")
    @PutMapping("/documents/{id}")
    public Result<Void> update(@PathVariable Long id,
            @Valid @RequestBody KnowledgeDocumentUpdateRequest request) {
        documentService.update(id, request);
        return Result.success();
    }

    @Operation(summary = "启停知识文档")
    @AuditLog(action = "KNOWLEDGE_DOCUMENT_ENABLED", resourceType = "KNOWLEDGE_DOCUMENT")
    @PreAuthorize("hasAuthority('knowledge:document:manage')")
    @PutMapping("/documents/{id}/enabled")
    public Result<Void> setEnabled(@PathVariable Long id,
            @Valid @RequestBody KnowledgeDocumentEnabledRequest request) {
        documentService.setEnabled(id, request.getEnabled());
        return Result.success();
    }

    @Operation(summary = "删除知识文档")
    @AuditLog(action = "KNOWLEDGE_DOCUMENT_DELETE", resourceType = "KNOWLEDGE_DOCUMENT")
    @PreAuthorize("hasAuthority('knowledge:document:manage')")
    @DeleteMapping("/documents/{id}")
    public Result<Void> delete(@PathVariable Long id) {
        documentService.delete(id);
        return Result.success();
    }

    @Operation(summary = "重新解析知识文档")
    @AuditLog(action = "KNOWLEDGE_DOCUMENT_REPARSE", resourceType = "KNOWLEDGE_DOCUMENT")
    @PreAuthorize("hasAuthority('knowledge:document:manage')")
    @PostMapping("/documents/{id}/reparse")
    public Result<Void> reparse(@PathVariable Long id) {
        documentService.reparse(id);
        return Result.success();
    }

    @Operation(summary = "知识检索调试")
    @PreAuthorize("hasAuthority('knowledge:search')")
    @PostMapping("/search")
    public Result<KnowledgeSearchResultVO> search(@Valid @RequestBody KnowledgeSearchRequest request) {
        return Result.success(searchService.search(request));
    }
}
