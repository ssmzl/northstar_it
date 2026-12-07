package com.northstar.it.knowledge.event;

import com.northstar.it.knowledge.entity.KbDocument;
import com.northstar.it.notification.event.EventEnvelope;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 知识库领域事件：payload 只包含 Python 索引所需的标识与版本。
 */
public final class KnowledgeEvents {

    public static final String DOCUMENT_UPLOADED = "knowledge.document.uploaded";
    public static final String DOCUMENT_DELETED = "knowledge.document.deleted";

    private KnowledgeEvents() {
    }

    public static EventEnvelope documentUploaded(KbDocument document) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("documentId", document.getId());
        payload.put("title", document.getTitle());
        payload.put("docType", document.getDocType());
        payload.put("categoryId", document.getCategoryId());
        payload.put("version", document.getVersion());
        payload.put("uploadedBy", document.getUploadedBy());
        return EventEnvelope.of(DOCUMENT_UPLOADED, payload);
    }

    public static EventEnvelope documentDeleted(KbDocument document, String reason) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("documentId", document.getId());
        payload.put("version", document.getVersion());
        payload.put("reason", reason);
        return EventEnvelope.of(DOCUMENT_DELETED, payload);
    }
}
