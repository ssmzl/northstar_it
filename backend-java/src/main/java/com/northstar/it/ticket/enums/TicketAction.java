package com.northstar.it.ticket.enums;

/**
 * 工单动作：既用于状态机流转，也作为操作历史中的动作编码。
 */
public enum TicketAction {

    CREATE,
    ASSIGN,
    CLAIM,
    START,
    RESOLVE,
    CONFIRM,
    REOPEN,
    REJECT,
    CLOSE,
    CANCEL,
    AUTO_CONFIRM,
    AUTO_CLOSE,
    EDIT,
    COMMENT,
    DELETE_COMMENT,
    SLA_WARN
}
