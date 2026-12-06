package com.northstar.it.ticket.enums;

/**
 * 工单状态。
 */
public enum TicketStatus {

    PENDING_ASSIGN,
    PENDING_PROCESS,
    PROCESSING,
    PENDING_CONFIRM,
    RESOLVED,
    CLOSED,
    REJECTED,
    CANCELLED;

    public boolean isTerminal() {
        return this == CLOSED || this == CANCELLED;
    }
}
