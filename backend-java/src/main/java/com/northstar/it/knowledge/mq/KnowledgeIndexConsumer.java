package com.northstar.it.knowledge.mq;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.northstar.it.common.integration.PythonClient;
import com.northstar.it.common.integration.dto.PythonDocumentMetadata;
import com.northstar.it.common.security.InternalTokenProperties;
import com.northstar.it.knowledge.domain.DocumentParseStatus;
import com.northstar.it.knowledge.entity.KbDocument;
import com.northstar.it.knowledge.event.KnowledgeEvents;
import com.northstar.it.knowledge.mapper.KbDocumentMapper;
import com.northstar.it.knowledge.storage.KnowledgeStorage;
import com.northstar.it.notification.event.EventEnvelope;
import com.northstar.it.notification.mq.MqConsumeLogService;
import com.northstar.it.notification.mq.RabbitMqConfig;
import java.nio.file.Path;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/**
 * 知识索引消费者：上传/删除事件转成 Python 向量操作。
 * 解析结果由 Python 回调内部接口写入，本消费者只负责置 PARSING 与失败兜底。
 */
@Component
public class KnowledgeIndexConsumer {

    private static final Logger log = LoggerFactory.getLogger(KnowledgeIndexConsumer.class);

    static final String CONSUMER_GROUP = "northstar-knowledge-index";
    private static final int MAX_ERROR_LENGTH = 500;
    private static final String PARSE_RESULT_PATH = "/internal/v1/knowledge/documents/";

    private final MqConsumeLogService consumeLogService;
    private final KbDocumentMapper documentMapper;
    private final KnowledgeStorage storage;
    private final PythonClient pythonClient;
    private final InternalTokenProperties internalTokenProperties;

    public KnowledgeIndexConsumer(MqConsumeLogService consumeLogService, KbDocumentMapper documentMapper,
            KnowledgeStorage storage, PythonClient pythonClient,
            InternalTokenProperties internalTokenProperties) {
        this.consumeLogService = consumeLogService;
        this.documentMapper = documentMapper;
        this.storage = storage;
        this.pythonClient = pythonClient;
        this.internalTokenProperties = internalTokenProperties;
    }

    @RabbitListener(queues = RabbitMqConfig.KNOWLEDGE_INDEX_QUEUE)
    public void onKnowledgeEvent(EventEnvelope event) {
        if (!consumeLogService.tryStart(event.getMessageId(), CONSUMER_GROUP, event.getEventType())) {
            log.debug("跳过重复知识事件 messageId={}", event.getMessageId());
            return;
        }
        try {
            dispatch(event);
            consumeLogService.markSuccess(event.getMessageId(), CONSUMER_GROUP);
        } catch (RuntimeException ex) {
            int retryCount = consumeLogService.markFailed(event.getMessageId(), CONSUMER_GROUP, ex.getMessage());
            log.error("知识事件处理失败 messageId={} eventType={} retry={}", event.getMessageId(),
                    event.getEventType(), retryCount, ex);
            throw ex;
        }
    }

    private void dispatch(EventEnvelope event) {
        String eventType = event.getEventType() == null ? "" : event.getEventType();
        switch (eventType) {
            case KnowledgeEvents.DOCUMENT_UPLOADED -> handleUploaded(event);
            case KnowledgeEvents.DOCUMENT_DELETED -> handleDeleted(event);
            default -> log.debug("忽略无关知识事件 eventType={}", eventType);
        }
    }

    private void handleUploaded(EventEnvelope event) {
        Map<String, Object> payload = event.getPayload();
        Long documentId = longValue(payload, "documentId");
        Integer version = intValue(payload, "version");
        if (documentId == null) {
            log.warn("知识索引事件缺少 documentId，跳过 messageId={}", event.getMessageId());
            return;
        }
        KbDocument document = documentMapper.selectById(documentId);
        if (document == null) {
            log.info("文档不存在或已删除，跳过索引 documentId={}", documentId);
            return;
        }
        if (version != null && !version.equals(document.getVersion())) {
            log.info("文档索引版本已过期，跳过 documentId={} eventVersion={} currentVersion={}",
                    documentId, version, document.getVersion());
            return;
        }
        markParsing(documentId);

        PythonDocumentMetadata metadata = new PythonDocumentMetadata(
                documentId,
                document.getTitle(),
                document.getDocType(),
                document.getCategoryId(),
                document.getVersion(),
                document.getEnabled() == null || document.getEnabled() == 1,
                document.getUploadedBy(),
                callbackUrl(documentId));
        Path file = storage.resolvePath(document.getStoragePath());
        try {
            pythonClient.indexDocument(file, metadata);
        } catch (RuntimeException ex) {
            markFailed(documentId, ex.getMessage());
            throw ex;
        }
    }

    private void handleDeleted(EventEnvelope event) {
        Map<String, Object> payload = event.getPayload();
        Long documentId = longValue(payload, "documentId");
        Integer version = intValue(payload, "version");
        if (documentId == null) {
            log.warn("文档删除事件缺少 documentId，跳过 messageId={}", event.getMessageId());
            return;
        }
        pythonClient.deleteDocumentVectors(documentId, version);
    }

    private void markParsing(Long documentId) {
        documentMapper.update(null, Wrappers.<KbDocument>lambdaUpdate()
                .eq(KbDocument::getId, documentId)
                .set(KbDocument::getParseStatus, DocumentParseStatus.PARSING.name())
                .set(KbDocument::getParseError, null));
    }

    private void markFailed(Long documentId, String errorMessage) {
        String message = errorMessage == null || errorMessage.isBlank() ? "索引失败" : errorMessage.trim();
        if (message.length() > MAX_ERROR_LENGTH) {
            message = message.substring(0, MAX_ERROR_LENGTH);
        }
        documentMapper.update(null, Wrappers.<KbDocument>lambdaUpdate()
                .eq(KbDocument::getId, documentId)
                .set(KbDocument::getParseStatus, DocumentParseStatus.FAILED.name())
                .set(KbDocument::getParseError, message));
    }

    private String callbackUrl(Long documentId) {
        String baseUrl = internalTokenProperties.getBaseUrl();
        String base = StringUtils.hasText(baseUrl) ? baseUrl.trim() : "http://localhost:8080";
        if (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + PARSE_RESULT_PATH + documentId + "/parse-result";
    }

    private static Long longValue(Map<String, Object> payload, String key) {
        Object value = payload == null ? null : payload.get(key);
        return value instanceof Number number ? number.longValue() : null;
    }

    private static Integer intValue(Map<String, Object> payload, String key) {
        Object value = payload == null ? null : payload.get(key);
        return value instanceof Number number ? number.intValue() : null;
    }
}
