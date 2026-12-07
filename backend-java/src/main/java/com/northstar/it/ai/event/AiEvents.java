package com.northstar.it.ai.event;

import com.northstar.it.notification.event.EventEnvelope;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * AI 领域事件：payload 只包含标识，不携带工单描述等正文内容。
 */
public final class AiEvents {

    public static final String TICKET_AI_REQUESTED = "ticket.ai.requested";

    private AiEvents() {
    }

    public static EventEnvelope ticketAiRequested(Long taskId, Long ticketId, Long applicantId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("taskId", taskId);
        payload.put("ticketId", ticketId);
        payload.put("applicantId", applicantId);
        return EventEnvelope.of(TICKET_AI_REQUESTED, payload);
    }
}
