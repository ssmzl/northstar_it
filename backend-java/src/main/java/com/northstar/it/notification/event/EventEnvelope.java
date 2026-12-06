package com.northstar.it.notification.event;

import com.northstar.it.common.web.TraceContext;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 异步事件信封，字段与 docs/api-contracts.md 第 14 节一致。
 */
public class EventEnvelope {

    private String messageId;
    private String eventType;
    private int eventVersion = 1;
    private String occurredAt;
    private String traceId;
    private String producer = "backend-java";
    private Map<String, Object> payload = new LinkedHashMap<>();

    public static EventEnvelope of(String eventType, Map<String, Object> payload) {
        EventEnvelope envelope = new EventEnvelope();
        envelope.setMessageId(UUID.randomUUID().toString());
        envelope.setEventType(eventType);
        envelope.setOccurredAt(OffsetDateTime.now(ZoneId.of("Asia/Shanghai")).toString());
        envelope.setTraceId(TraceContext.currentTraceId());
        envelope.setPayload(payload);
        return envelope;
    }

    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    public String getEventType() {
        return eventType;
    }

    public void setEventType(String eventType) {
        this.eventType = eventType;
    }

    public int getEventVersion() {
        return eventVersion;
    }

    public void setEventVersion(int eventVersion) {
        this.eventVersion = eventVersion;
    }

    public String getOccurredAt() {
        return occurredAt;
    }

    public void setOccurredAt(String occurredAt) {
        this.occurredAt = occurredAt;
    }

    public String getTraceId() {
        return traceId;
    }

    public void setTraceId(String traceId) {
        this.traceId = traceId;
    }

    public String getProducer() {
        return producer;
    }

    public void setProducer(String producer) {
        this.producer = producer;
    }

    public Map<String, Object> getPayload() {
        return payload;
    }

    public void setPayload(Map<String, Object> payload) {
        this.payload = payload;
    }
}
