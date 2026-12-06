package com.northstar.it.ticket.enums;

/**
 * 工单类型与业务编号前缀。
 */
public enum TicketType {

    INCIDENT("INC"),
    ACCESS_REQUEST("REQ"),
    SERVICE_REQUEST("SRV");

    private final String prefix;

    TicketType(String prefix) {
        this.prefix = prefix;
    }

    public String getPrefix() {
        return prefix;
    }
}
