package com.northstar.it.ticket.dto;

import jakarta.validation.constraints.Size;

public class TicketConfirmRequest {

    @Size(max = 500, message = "备注长度不能超过 500")
    private String comment;

    private Integer expectedVersion;

    public String getComment() {
        return comment;
    }

    public void setComment(String comment) {
        this.comment = comment;
    }

    public Integer getExpectedVersion() {
        return expectedVersion;
    }

    public void setExpectedVersion(Integer expectedVersion) {
        this.expectedVersion = expectedVersion;
    }
}
