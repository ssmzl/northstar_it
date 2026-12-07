package com.northstar.it.knowledge.mq;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.conditions.Wrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;
import com.northstar.it.common.integration.PythonClient;
import com.northstar.it.common.integration.dto.PythonDocumentMetadata;
import com.northstar.it.common.security.InternalTokenProperties;
import com.northstar.it.knowledge.entity.KbDocument;
import com.northstar.it.knowledge.event.KnowledgeEvents;
import com.northstar.it.knowledge.mapper.KbDocumentMapper;
import com.northstar.it.knowledge.storage.KnowledgeStorage;
import com.northstar.it.notification.event.EventEnvelope;
import com.northstar.it.notification.mq.MqConsumeLogService;
import java.nio.file.Path;
import java.util.Map;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class KnowledgeIndexConsumerTest {

    private static final String GROUP = "northstar-knowledge-index";

    @Mock
    private MqConsumeLogService consumeLogService;

    @Mock
    private KbDocumentMapper documentMapper;

    @Mock
    private KnowledgeStorage storage;

    @Mock
    private PythonClient pythonClient;

    private KnowledgeIndexConsumer consumer;

    @BeforeAll
    static void initTableInfo() {
        // 纯单元测试没有 MyBatis 上下文，需要手动注册 Lambda 缓存
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""),
                KbDocument.class);
    }

    @BeforeEach
    void setUp() {
        InternalTokenProperties internalProperties = new InternalTokenProperties();
        internalProperties.setBaseUrl("http://backend-java:8080");
        consumer = new KnowledgeIndexConsumer(consumeLogService, documentMapper, storage, pythonClient,
                internalProperties);
    }

    @Test
    void staleVersionIsSkipped() {
        when(consumeLogService.tryStart(anyString(), eq(GROUP), anyString())).thenReturn(true);
        when(documentMapper.selectById(21L)).thenReturn(document(2));

        EventEnvelope event = uploadedEvent(1);
        consumer.onKnowledgeEvent(event);

        verify(pythonClient, never()).indexDocument(any(), any());
        verify(documentMapper, never()).update(any(), any());
        verify(consumeLogService).markSuccess(event.getMessageId(), GROUP);
    }

    @Test
    void uploadEventMarksParsingAndCallsPython() {
        when(consumeLogService.tryStart(anyString(), eq(GROUP), anyString())).thenReturn(true);
        when(documentMapper.selectById(21L)).thenReturn(document(1));
        when(storage.resolvePath("knowledge/202612/uuid.md")).thenReturn(Path.of("pom.xml"));

        consumer.onKnowledgeEvent(uploadedEvent(1));

        LambdaUpdateWrapper<KbDocument> wrapper = capturedUpdate(1);
        assertThat(wrapper.getParamNameValuePairs().values()).contains("PARSING");

        ArgumentCaptor<PythonDocumentMetadata> metadataCaptor =
                ArgumentCaptor.forClass(PythonDocumentMetadata.class);
        verify(pythonClient).indexDocument(any(Path.class), metadataCaptor.capture());
        PythonDocumentMetadata metadata = metadataCaptor.getValue();
        assertThat(metadata.documentId()).isEqualTo(21L);
        assertThat(metadata.version()).isEqualTo(1);
        assertThat(metadata.docType()).isEqualTo("MD");
        assertThat(metadata.enabled()).isTrue();
        assertThat(metadata.callbackUrl())
                .isEqualTo("http://backend-java:8080/internal/v1/knowledge/documents/21/parse-result");
    }

    @Test
    void indexFailureMarksFailedAndRethrows() {
        when(consumeLogService.tryStart(anyString(), eq(GROUP), anyString())).thenReturn(true);
        when(documentMapper.selectById(21L)).thenReturn(document(1));
        when(storage.resolvePath("knowledge/202612/uuid.md")).thenReturn(Path.of("pom.xml"));
        doThrow(new BizException(ErrorCode.DEPENDENCY_UNAVAILABLE, "文档索引失败：依赖服务不可用"))
                .when(pythonClient).indexDocument(any(), any());

        EventEnvelope event = uploadedEvent(1);

        assertThatThrownBy(() -> consumer.onKnowledgeEvent(event)).isInstanceOf(BizException.class);

        LambdaUpdateWrapper<KbDocument> wrapper = capturedUpdate(2);
        assertThat(wrapper.getParamNameValuePairs().values()).contains("FAILED");
        assertThat(wrapper.getParamNameValuePairs().values())
                .anySatisfy(value -> assertThat(String.valueOf(value)).contains("文档索引失败"));
        verify(consumeLogService).markFailed(eq(event.getMessageId()), eq(GROUP), anyString());
        verify(consumeLogService, never()).markSuccess(anyString(), anyString());
    }

    @Test
    void duplicateMessageIsSkipped() {
        when(consumeLogService.tryStart(anyString(), eq(GROUP), anyString())).thenReturn(false);

        consumer.onKnowledgeEvent(uploadedEvent(1));

        verify(documentMapper, never()).selectById(any());
        verify(pythonClient, never()).indexDocument(any(), any());
    }

    @Test
    void deleteEventRemovesVectors() {
        when(consumeLogService.tryStart(anyString(), eq(GROUP), anyString())).thenReturn(true);
        EventEnvelope event = EventEnvelope.of(KnowledgeEvents.DOCUMENT_DELETED,
                Map.of("documentId", 21, "version", 2, "reason", "MANUAL"));

        consumer.onKnowledgeEvent(event);

        verify(pythonClient).deleteDocumentVectors(21L, 2);
        verify(consumeLogService).markSuccess(event.getMessageId(), GROUP);
    }

    private EventEnvelope uploadedEvent(int version) {
        return EventEnvelope.of(KnowledgeEvents.DOCUMENT_UPLOADED,
                Map.of("documentId", 21, "version", version, "docType", "MD"));
    }

    @SuppressWarnings("unchecked")
    private LambdaUpdateWrapper<KbDocument> capturedUpdate(int times) {
        ArgumentCaptor<Wrapper<KbDocument>> captor = ArgumentCaptor.forClass(Wrapper.class);
        verify(documentMapper, times(times)).update(isNull(), captor.capture());
        return (LambdaUpdateWrapper<KbDocument>) captor.getValue();
    }

    private KbDocument document(int version) {
        KbDocument document = new KbDocument();
        document.setId(21L);
        document.setTitle("VPN 指南");
        document.setDocType("MD");
        document.setCategoryId(2L);
        document.setStoragePath("knowledge/202612/uuid.md");
        document.setParseStatus("UPLOADED");
        document.setVersion(version);
        document.setEnabled(1);
        return document;
    }
}
