package com.northstar.it.knowledge.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.integration.PythonClient;
import com.northstar.it.common.security.LoginUser;
import com.northstar.it.knowledge.dto.KnowledgeParseResultRequest;
import com.northstar.it.knowledge.entity.KbCategory;
import com.northstar.it.knowledge.entity.KbDocument;
import com.northstar.it.knowledge.mapper.KbCategoryMapper;
import com.northstar.it.knowledge.mapper.KbDocumentMapper;
import com.northstar.it.knowledge.storage.KnowledgeStorage;
import com.northstar.it.knowledge.vo.KnowledgeDocumentUploadVO;
import com.northstar.it.notification.event.DomainEventPublisher;
import com.northstar.it.notification.event.EventEnvelope;
import java.time.LocalDateTime;
import java.util.List;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

@ExtendWith(MockitoExtension.class)
class KnowledgeDocumentServiceImplTest {

    @Mock
    private KbDocumentMapper documentMapper;

    @Mock
    private KbCategoryMapper categoryMapper;

    @Mock
    private KnowledgeStorage storage;

    @Mock
    private PythonClient pythonClient;

    @Mock
    private DomainEventPublisher eventPublisher;

    private KnowledgeDocumentServiceImpl service;

    @BeforeAll
    static void initTableInfo() {
        // 纯单元测试没有 MyBatis 上下文，需要手动注册 Lambda 缓存
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                KbDocument.class);
    }

    @BeforeEach
    void setUp() {
        service = new KnowledgeDocumentServiceImpl(documentMapper, categoryMapper, storage, pythonClient,
                eventPublisher);
        LoginUser user = new LoginUser();
        user.setUserId(7L);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of()));
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void setEnabledKeepsDatabaseWhenPythonFails() {
        when(documentMapper.selectById(21L)).thenReturn(document(1, "MD"));
        doThrow(new BizException(ErrorCode.DEPENDENCY_UNAVAILABLE, "同步文档元数据失败：依赖服务不可用"))
                .when(pythonClient).syncDocumentMetadata(21L, false);

        BizException ex = catchThrowableOfType(() -> service.setEnabled(21L, false), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.DEPENDENCY_UNAVAILABLE);
        verify(documentMapper, never()).updateById(any(KbDocument.class));
    }

    @Test
    void setEnabledPersistsAfterPythonSync() {
        when(documentMapper.selectById(21L)).thenReturn(document(1, "MD"));

        service.setEnabled(21L, false);

        verify(pythonClient).syncDocumentMetadata(21L, false);
        ArgumentCaptor<KbDocument> captor = ArgumentCaptor.forClass(KbDocument.class);
        verify(documentMapper).updateById(captor.capture());
        assertThat(captor.getValue().getEnabled()).isZero();
    }

    @Test
    void parseResultIgnoresStaleVersion() {
        when(documentMapper.selectById(21L)).thenReturn(document(2, "MD"));
        KnowledgeParseResultRequest request = parseResult("PARSED", 1, 18, null);

        service.applyParseResult(21L, request);

        verify(documentMapper, never()).update(any(), any());
    }

    @Test
    void parseResultMarksParsedWithChunkCount() {
        when(documentMapper.selectById(21L)).thenReturn(document(1, "MD"));
        KnowledgeParseResultRequest request = parseResult("PARSED", 1, 18, "ignored error");

        service.applyParseResult(21L, request);

        LambdaUpdateWrapper<KbDocument> wrapper = capturedUpdate();
        assertThat(wrapper.getParamNameValuePairs().values()).contains("PARSED", 18, null);
    }

    @Test
    void parseResultTruncatesFailedError() {
        when(documentMapper.selectById(21L)).thenReturn(document(1, "MD"));
        KnowledgeParseResultRequest request = parseResult("FAILED", 1, 0, "e".repeat(600));

        service.applyParseResult(21L, request);

        LambdaUpdateWrapper<KbDocument> wrapper = capturedUpdate();
        assertThat(wrapper.getParamNameValuePairs().values())
                .contains("FAILED")
                .anySatisfy(value -> {
                    if (value instanceof String text) {
                        assertThat(text).hasSize(500);
                    }
                });
    }

    @Test
    void parseResultRejectsUnsupportedStatus() {
        KnowledgeParseResultRequest request = parseResult("PENDING", 1, 0, null);

        BizException ex = catchThrowableOfType(() -> service.applyParseResult(21L, request), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.PARAM_INVALID);
        verify(documentMapper, never()).selectById(anyLong());
    }

    @Test
    void parseResultIgnoresDeletedDocument() {
        when(documentMapper.selectById(21L)).thenReturn(null);

        service.applyParseResult(21L, parseResult("PARSED", 1, 3, null));

        verify(documentMapper, never()).update(any(), any());
    }

    @Test
    void markParsingTimeoutReturnsAffectedRows() {
        when(documentMapper.update(isNull(), any())).thenReturn(3);

        assertThat(service.markParsingTimeout()).isEqualTo(3);
    }

    @Test
    void uploadStoresMetadataAndPublishesEventAfterCommit() {
        when(categoryMapper.selectById(2L)).thenReturn(category());
        when(storage.store(any())).thenReturn(new KnowledgeStorage.StoredFile("VPN 指南.md",
                "uuid.md", "knowledge/202612/uuid.md", "text/markdown", "MD", 12L, "hash"));
        when(documentMapper.insert(any(KbDocument.class))).thenAnswer(invocation -> {
            ((KbDocument) invocation.getArgument(0)).setId(21L);
            return 1;
        });
        MockMultipartFile file = new MockMultipartFile("file", "VPN 指南.md", "text/markdown",
                "# 内容".getBytes());

        KnowledgeDocumentUploadVO result = service.upload(file, " VPN 指南 ", 2L);

        assertThat(result.id()).isEqualTo(21L);
        assertThat(result.parseStatus()).isEqualTo("UPLOADED");
        ArgumentCaptor<KbDocument> documentCaptor = ArgumentCaptor.forClass(KbDocument.class);
        verify(documentMapper).insert(documentCaptor.capture());
        KbDocument saved = documentCaptor.getValue();
        assertThat(saved.getTitle()).isEqualTo("VPN 指南");
        assertThat(saved.getVersion()).isZero();
        assertThat(saved.getEnabled()).isEqualTo(1);
        assertThat(saved.getChunkCount()).isZero();
        assertThat(saved.getUploadedBy()).isEqualTo(7L);
        assertThat(saved.getStoragePath()).isEqualTo("knowledge/202612/uuid.md");

        ArgumentCaptor<EventEnvelope> eventCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(eventPublisher).publishAfterCommit(eventCaptor.capture());
        EventEnvelope event = eventCaptor.getValue();
        assertThat(event.getEventType()).isEqualTo("knowledge.document.uploaded");
        assertThat(event.getPayload()).containsEntry("documentId", 21L).containsEntry("version", 0);
    }

    @Test
    void uploadRejectsBlankTitle() {
        MockMultipartFile file = new MockMultipartFile("file", "a.md", "text/markdown", "# 内容".getBytes());

        BizException ex = catchThrowableOfType(() -> service.upload(file, "  ", null), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.PARAM_INVALID);
        verify(storage, never()).store(any());
        verify(documentMapper, never()).insert(any(KbDocument.class));
    }

    @Test
    void uploadRejectsMissingCategory() {
        when(categoryMapper.selectById(9L)).thenReturn(null);
        MockMultipartFile file = new MockMultipartFile("file", "a.md", "text/markdown", "# 内容".getBytes());

        BizException ex = catchThrowableOfType(() -> service.upload(file, "指南", 9L), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
        verify(storage, never()).store(any());
    }

    @Test
    void reparseBumpsVersionAndRepublishesUploadedEvent() {
        when(documentMapper.selectById(21L)).thenReturn(document(1, "MD"));
        when(storage.resolvePath("knowledge/202612/uuid.md"))
                .thenReturn(java.nio.file.Path.of("pom.xml"));

        service.reparse(21L);

        LambdaUpdateWrapper<KbDocument> wrapper = capturedUpdate();
        assertThat(wrapper.getParamNameValuePairs().values()).contains(2, "UPLOADED", 0, null);
        ArgumentCaptor<EventEnvelope> eventCaptor = ArgumentCaptor.forClass(EventEnvelope.class);
        verify(eventPublisher).publishAfterCommit(eventCaptor.capture());
        assertThat(eventCaptor.getValue().getPayload()).containsEntry("version", 2);
    }

    @Test
    void reparseRejectsMissingFile() {
        when(documentMapper.selectById(21L)).thenReturn(document(1, "MD"));
        when(storage.resolvePath("knowledge/202612/uuid.md"))
                .thenReturn(java.nio.file.Path.of("not-exists-file.md"));

        BizException ex = catchThrowableOfType(() -> service.reparse(21L), BizException.class);

        assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.NOT_FOUND);
        verify(eventPublisher, never()).publishAfterCommit(any());
    }

    @SuppressWarnings("unchecked")
    private LambdaUpdateWrapper<KbDocument> capturedUpdate() {
        ArgumentCaptor<Wrapper<KbDocument>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(documentMapper).update(isNull(), captor.capture());
        return (LambdaUpdateWrapper<KbDocument>) captor.getValue();
    }

    private KnowledgeParseResultRequest parseResult(String status, Integer version, Integer chunkCount,
            String error) {
        KnowledgeParseResultRequest request = new KnowledgeParseResultRequest();
        request.setDocumentId(21L);
        request.setVersion(version);
        request.setStatus(status);
        request.setChunkCount(chunkCount);
        request.setParseError(error);
        return request;
    }

    private KbDocument document(int version, String docType) {
        KbDocument document = new KbDocument();
        document.setId(21L);
        document.setTitle("VPN 指南");
        document.setDocType(docType);
        document.setCategoryId(2L);
        document.setStoragePath("knowledge/202612/uuid.md");
        document.setParseStatus("PARSING");
        document.setVersion(version);
        document.setEnabled(1);
        document.setChunkCount(0);
        document.setUploadedBy(7L);
        document.setCreatedAt(LocalDateTime.of(2026, 12, 5, 10, 0, 0));
        return document;
    }

    private KbCategory category() {
        KbCategory category = new KbCategory();
        category.setId(2L);
        category.setParentId(0L);
        category.setName("网络");
        category.setCode("NETWORK");
        category.setStatus(1);
        return category;
    }
}
