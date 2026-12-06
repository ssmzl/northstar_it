package com.northstar.it.ticket.dto;

/**
 * 无额外字段的动作（领取、受理）只接受可选版本号。
 */
public class TicketVersionRequest {

    private Integer expectedVersion;

    public Integer getExpectedVersion() {
        return expectedVersion;
    }

    public void setExpectedVersion(Integer expectedVersion) {
        this.expectedVersion = expectedVersion;
    }
}
