package com.northstar.it.knowledge.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.northstar.it.common.api.PageResult;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.integration.PythonClient;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.common.security.SecurityUtils;
import com.northstar.it.knowledge.domain.DocumentParseStatus;
import com.northstar.it.knowledge.dto.KnowledgeDocumentQuery;
import com.northstar.it.knowledge.dto.KnowledgeDocumentUpdateRequest;
import com.northstar.it.knowledge.dto.KnowledgeParseResultRequest;
import com.northstar.it.knowledge.entity.KbCategory;
import com.northstar.it.knowledge.entity.KbDocument;
import com.northstar.it.knowledge.event.KnowledgeEvents;
import com.northstar.it.knowledge.mapper.KbCategoryMapper;
import com.northstar.it.knowledge.mapper.KbDocumentMapper;
import com.northstar.it.knowledge.storage.KnowledgeStorage;
import com.northstar.it.knowledge.vo.KnowledgeDocumentDetailVO;
import com.northstar.it.knowledge.vo.KnowledgeDocumentListItemVO;
import com.northstar.it.knowledge.vo.KnowledgeDocumentUploadVO;
import com.northstar.it.notification.event.DomainEventPublisher;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

/**
 * 知识文档元数据服务：文件落盘在 Java 侧完成，解析、切片与向量化由 Python 异步执行。
 */
@Service
public class KnowledgeDocumentServiceImpl implements KnowledgeDocumentService {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeDocumentServiceImpl.class);

    private static final int MAX_TITLE_LENGTH = 200;
    private static final int MAX_PARSE_ERROR_LENGTH = 500;
    private static final long MAX_PAGE_SIZE = 100;
    private static final Duration PARSING_TIMEOUT = Duration.ofMinutes(10);
    private static final String TIMEOUT_ERROR = "解析回调超时";
    private static final String DEFAULT_PARSE_ERROR = "解析失败";
    private static final String DELETE_REASON = "MANUAL";

    private final KbDocumentMapper documentMapper;
    private final KbCategoryMapper categoryMapper;
    private final KnowledgeStorage storage;
    private final PythonClient pythonClient;
    private final DomainEventPublisher eventPublisher;

    public KnowledgeDocumentServiceImpl(KbDocumentMapper documentMapper, KbCategoryMapper categoryMapper,
            KnowledgeStorage storage, PythonClient pythonClient, DomainEventPublisher eventPublisher) {
        this.documentMapper = documentMapper;
        this.categoryMapper = categoryMapper;
        this.storage = storage;
        this.pythonClient = pythonClient;
        this.eventPublisher = eventPublisher;
    }

    @Override
    @Transactional
    public KnowledgeDocumentUploadVO upload(MultipartFile file, String title, Long categoryId) {
        LoginUser user = SecurityUtils.currentUser();
        String normalizedTitle = normalizeTitle(title);
        validateCategory(categoryId);

        KnowledgeStorage.StoredFile storedFile = storage.store(file);
        KbDocument document = new KbDocument();
        document.setCategoryId(categoryId);
        document.setTitle(normalizedTitle);
        document.setOriginalName(storedFile.originalName());
        document.setStoredName(storedFile.storedName());
        document.setStoragePath(storedFile.storagePath());
        document.setContentType(storedFile.contentType());
        document.setDocType(storedFile.docType());
        document.setFileSize(storedFile.fileSize());
        document.setFileHash(storedFile.fileHash());
        document.setParseStatus(DocumentParseStatus.UPLOADED.name());
        document.setChunkCount(0);
        document.setEnabled(1);
        document.setVersion(0);
        document.setUploadedBy(user.getUserId());
        document.setCreatedAt(LocalDateTime.now());
        documentMapper.insert(document);

        eventPublisher.publishAfterCommit(KnowledgeEvents.documentUploaded(document));
        return new KnowledgeDocumentUploadVO(document.getId(), document.getParseStatus());
    }

    @Override
    public PageResult<KnowledgeDocumentListItemVO> page(KnowledgeDocumentQuery query) {
        long pageNum = Math.max(1, query.getPageNum());
        long pageSize = Math.min(MAX_PAGE_SIZE, Math.max(1, query.getPageSize()));
        LambdaQueryWrapper<KbDocument> wrapper = Wrappers.<KbDocument>lambdaQuery();
        if (StringUtils.hasText(query.getKeyword())) {
            String keyword = query.getKeyword().trim();
            wrapper.and(item -> item.like(KbDocument::getTitle, keyword)
                    .or()
                    .like(KbDocument::getOriginalName, keyword));
        }
        if (query.getCategoryId() != null) {
            wrapper.eq(KbDocument::getCategoryId, query.getCategoryId());
        }
        if (StringUtils.hasText(query.getParseStatus())) {
            DocumentParseStatus status = DocumentParseStatus.from(query.getParseStatus());
            if (status == null) {
                throw new BizException(ErrorCode.PARAM_INVALID, "解析状态不合法");
            }
            wrapper.eq(KbDocument::getParseStatus, status.name());
        }
        if (query.getEnabled() != null) {
            wrapper.eq(KbDocument::getEnabled, query.getEnabled() ? 1 : 0);
        }
        wrapper.orderByDesc(KbDocument::getCreatedAt).orderByDesc(KbDocument::getId);

        Page<KbDocument> page = documentMapper.selectPage(new Page<>(pageNum, pageSize), wrapper);
        List<KnowledgeDocumentListItemVO> list = page.getRecords().stream()
                .map(this::toListItem)
                .toList();
        return PageResult.of(list, page.getTotal(), pageNum, pageSize);
    }

    @Override
    public KnowledgeDocumentDetailVO detail(Long id) {
        return toDetail(getRequired(id));
    }

    @Override
    @Transactional
    public void update(Long id, KnowledgeDocumentUpdateRequest request) {
        getRequired(id);
        String normalizedTitle = normalizeTitle(request.getTitle());
        if (request.getCategoryId() != null) {
            validateCategory(request.getCategoryId());
        }
        KbDocument update = new KbDocument();
        update.setId(id);
        update.setTitle(normalizedTitle);
        update.setCategoryId(request.getCategoryId());
        documentMapper.updateById(update);
    }

    @Override
    @Transactional
    public void setEnabled(Long id, boolean enabled) {
        getRequired(id);
        // 先同步向量库 payload：失败时抛 50302，数据库保持原状态
        pythonClient.syncDocumentMetadata(id, enabled);
        KbDocument update = new KbDocument();
        update.setId(id);
        update.setEnabled(enabled ? 1 : 0);
        documentMapper.updateById(update);
    }

    @Override
    @Transactional
    public void delete(Long id) {
        KbDocument document = getRequired(id);
        documentMapper.deleteById(id);
        eventPublisher.publishAfterCommit(KnowledgeEvents.documentDeleted(document, DELETE_REASON));
    }

    @Override
    @Transactional
    public void reparse(Long id) {
        KbDocument document = getRequired(id);
        Path file = storage.resolvePath(document.getStoragePath());
        if (!Files.isReadable(file)) {
            throw new BizException(ErrorCode.NOT_FOUND, "文档文件不存在，请重新上传");
        }
        int newVersion = document.getVersion() == null ? 1 : document.getVersion() + 1;
        documentMapper.update(null, Wrappers.<KbDocument>lambdaUpdate()
                .eq(KbDocument::getId, id)
                .set(KbDocument::getVersion, newVersion)
                .set(KbDocument::getParseStatus, DocumentParseStatus.UPLOADED.name())
                .set(KbDocument::getParseError, null)
                .set(KbDocument::getChunkCount, 0)
                .set(KbDocument::getParsedAt, null));
        document.setVersion(newVersion);
        document.setParseStatus(DocumentParseStatus.UPLOADED.name());
        eventPublisher.publishAfterCommit(KnowledgeEvents.documentUploaded(document));
    }

    @Override
    @Transactional
    public void applyParseResult(Long documentId, KnowledgeParseResultRequest request) {
        Long targetId = documentId == null ? request.getDocumentId() : documentId;
        if (targetId == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "documentId 不能为空");
        }
        if (request.getDocumentId() != null && !request.getDocumentId().equals(targetId)) {
            throw new BizException(ErrorCode.PARAM_INVALID, "documentId 与请求路径不一致");
        }
        DocumentParseStatus status = DocumentParseStatus.from(request.getStatus());
        if (status != DocumentParseStatus.PARSED && status != DocumentParseStatus.FAILED) {
            throw new BizException(ErrorCode.PARAM_INVALID, "status 仅支持 PARSED/FAILED");
        }
        KbDocument document = documentMapper.selectById(targetId);
        if (document == null) {
            log.info("解析回写的文档不存在或已删除，忽略 documentId={}", targetId);
            return;
        }
        if (request.getVersion() == null || !request.getVersion().equals(document.getVersion())) {
            log.info("解析回调版本已过期，忽略 documentId={} callbackVersion={} currentVersion={}",
                    targetId, request.getVersion(), document.getVersion());
            return;
        }
        if (status == DocumentParseStatus.PARSED) {
            int chunkCount = request.getChunkCount() == null ? 0 : Math.max(0, request.getChunkCount());
            documentMapper.update(null, Wrappers.<KbDocument>lambdaUpdate()
                    .eq(KbDocument::getId, document.getId())
                    .set(KbDocument::getParseStatus, DocumentParseStatus.PARSED.name())
                    .set(KbDocument::getChunkCount, chunkCount)
                    .set(KbDocument::getParseError, null)
                    .set(KbDocument::getParsedAt, LocalDateTime.now()));
            return;
        }
        documentMapper.update(null, Wrappers.<KbDocument>lambdaUpdate()
                .eq(KbDocument::getId, document.getId())
                .set(KbDocument::getParseStatus, DocumentParseStatus.FAILED.name())
                .set(KbDocument::getParseError, truncateParseError(request.getParseError()))
                .set(KbDocument::getParsedAt, null));
    }

    @Override
    @Transactional
    public int markParsingTimeout() {
        LocalDateTime deadline = LocalDateTime.now().minus(PARSING_TIMEOUT);
        int updated = documentMapper.update(null, Wrappers.<KbDocument>lambdaUpdate()
                .eq(KbDocument::getParseStatus, DocumentParseStatus.PARSING.name())
                .lt(KbDocument::getUpdatedAt, deadline)
                .set(KbDocument::getParseStatus, DocumentParseStatus.FAILED.name())
                .set(KbDocument::getParseError, TIMEOUT_ERROR)
                .set(KbDocument::getParsedAt, null));
        if (updated > 0) {
            log.warn("解析回调超时，标记为 FAILED 的文档数={}", updated);
        }
        return updated;
    }

    private KbDocument getRequired(Long id) {
        if (id == null) {
            throw new BizException(ErrorCode.PARAM_INVALID, "文档 ID 不能为空");
        }
        KbDocument document = documentMapper.selectById(id);
        if (document == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "文档不存在");
        }
        return document;
    }

    private void validateCategory(Long categoryId) {
        if (categoryId == null) {
            return;
        }
        KbCategory category = categoryMapper.selectById(categoryId);
        if (category == null) {
            throw new BizException(ErrorCode.NOT_FOUND, "分类不存在");
        }
    }

    private String normalizeTitle(String title) {
        String value = title == null ? "" : title.trim();
        if (value.isEmpty()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "文档标题不能为空");
        }
        if (value.length() > MAX_TITLE_LENGTH) {
            throw new BizException(ErrorCode.PARAM_INVALID, "文档标题不能超过 200 字");
        }
        return value;
    }

    private String truncateParseError(String parseError) {
        String value = parseError == null ? "" : parseError.replaceAll("[\\r\\n]", " ").trim();
        if (value.isEmpty()) {
            return DEFAULT_PARSE_ERROR;
        }
        return value.length() > MAX_PARSE_ERROR_LENGTH ? value.substring(0, MAX_PARSE_ERROR_LENGTH) : value;
    }

    private KnowledgeDocumentListItemVO toListItem(KbDocument document) {
        KnowledgeDocumentListItemVO item = new KnowledgeDocumentListItemVO();
        item.setId(document.getId());
        item.setTitle(document.getTitle());
        item.setOriginalName(document.getOriginalName());
        item.setCategoryId(document.getCategoryId());
        item.setDocType(document.getDocType());
        item.setFileSize(document.getFileSize());
        item.setParseStatus(document.getParseStatus());
        item.setChunkCount(document.getChunkCount());
        item.setEnabled(document.getEnabled());
        item.setVersion(document.getVersion());
        item.setUploadedBy(document.getUploadedBy());
        item.setCreatedAt(document.getCreatedAt());
        item.setUpdatedAt(document.getUpdatedAt());
        return item;
    }

    private KnowledgeDocumentDetailVO toDetail(KbDocument document) {
        KnowledgeDocumentDetailVO detail = new KnowledgeDocumentDetailVO();
        detail.setId(document.getId());
        detail.setTitle(document.getTitle());
        detail.setOriginalName(document.getOriginalName());
        detail.setCategoryId(document.getCategoryId());
        detail.setDocType(document.getDocType());
        detail.setFileSize(document.getFileSize());
        detail.setParseStatus(document.getParseStatus());
        detail.setParseError(document.getParseError());
        detail.setChunkCount(document.getChunkCount());
        detail.setEnabled(document.getEnabled());
        detail.setVersion(document.getVersion());
        detail.setUploadedBy(document.getUploadedBy());
        detail.setParsedAt(document.getParsedAt());
        detail.setCreatedAt(document.getCreatedAt());
        detail.setUpdatedAt(document.getUpdatedAt());
        return detail;
    }
}
