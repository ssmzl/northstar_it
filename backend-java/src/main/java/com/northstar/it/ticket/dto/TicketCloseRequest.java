package com.northstar.it.ticket.dto;

import jakarta.validation.constraints.Size;

public class TicketCloseRequest {

    @Size(max = 500, message = "备注长度不能超过 500")
    private String remark;

    private Integer expectedVersion;

    public String getRemark() {
        return remark;
    }

    public void setRemark(String remark) {
        this.remark = remark;
    }

    public Integer getExpectedVersion() {
        return expectedVersion;
    }

    public void setExpectedVersion(Integer expectedVersion) {
        this.expectedVersion = expectedVersion;
    }
}
