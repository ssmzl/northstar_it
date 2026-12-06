package com.northstar.it.ticket.event;

import com.northstar.it.notification.event.EventEnvelope;
import com.northstar.it.ticket.entity.SysTicket;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 工单领域事件构造：payload 只包含消费端需要的字段，不携带完整描述以外的敏感信息。
 */
public final class TicketEvents {

    public static final String TICKET_CREATED = "ticket.created";
    public static final String TICKET_ASSIGNED = "ticket.assigned";
    public static final String TICKET_STATUS_CHANGED = "ticket.status.changed";

    private TicketEvents() {
    }

    public static EventEnvelope created(SysTicket ticket) {
        Map<String, Object> payload = basePayload(ticket);
        payload.put("description", ticket.getDescription());
        payload.put("applicantId", ticket.getApplicantId());
        payload.put("departmentId", ticket.getDepartmentId());
        payload.put("createdAt", ticket.getCreatedAt() == null ? null : ticket.getCreatedAt().toString());
        return EventEnvelope.of(TICKET_CREATED, payload);
    }

    public static EventEnvelope assigned(SysTicket ticket, Long fromAssigneeId, Long operatorId, String remark) {
        Map<String, Object> payload = basePayload(ticket);
        payload.put("fromAssigneeId", fromAssigneeId);
        payload.put("toAssigneeId", ticket.getAssigneeId());
        payload.put("operatorId", operatorId);
        payload.put("remark", remark);
        return EventEnvelope.of(TICKET_ASSIGNED, payload);
    }

    public static EventEnvelope statusChanged(SysTicket ticket, String fromStatus, String action,
            Long operatorId, String operatorType, String remark) {
        Map<String, Object> payload = basePayload(ticket);
        payload.put("fromStatus", fromStatus);
        payload.put("toStatus", ticket.getStatus());
        payload.put("action", action);
        payload.put("operatorId", operatorId);
        payload.put("operatorType", operatorType);
        payload.put("remark", remark);
        payload.put("applicantId", ticket.getApplicantId());
        payload.put("assigneeId", ticket.getAssigneeId());
        return EventEnvelope.of(TICKET_STATUS_CHANGED, payload);
    }

    private static Map<String, Object> basePayload(SysTicket ticket) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("ticketId", ticket.getId());
        payload.put("ticketNo", ticket.getTicketNo());
        payload.put("title", ticket.getTitle());
        payload.put("type", ticket.getType());
        payload.put("priority", ticket.getPriority());
        payload.put("status", ticket.getStatus());
        return payload;
    }
}
