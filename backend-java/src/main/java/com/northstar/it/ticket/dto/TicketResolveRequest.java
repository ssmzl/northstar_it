package com.northstar.it.ticket.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public class TicketResolveRequest {

    @NotBlank(message = "解决方案不能为空")
    @Size(min = 10, max = 5000, message = "解决方案长度需在 10-5000 之间")
    private String solution;

    private Integer expectedVersion;

    public String getSolution() {
        return solution;
    }

    public void setSolution(String solution) {
        this.solution = solution;
    }

    public Integer getExpectedVersion() {
        return expectedVersion;
    }

    public void setExpectedVersion(Integer expectedVersion) {
        this.expectedVersion = expectedVersion;
    }
}
