package com.northstar.it.ticket.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 需要原因的动作：驳回、重新打开、撤销。
 */
public class TicketReasonRequest {

    @NotBlank(message = "原因不能为空")
    @Size(max = 500, message = "原因长度不能超过 500")
    private String reason;

    private Integer expectedVersion;

    public String getReason() {
        return reason;
    }

    public void setReason(String reason) {
        this.reason = reason;
    }

    public Integer getExpectedVersion() {
        return expectedVersion;
    }

    public void setExpectedVersion(Integer expectedVersion) {
        this.expectedVersion = expectedVersion;
    }
}
