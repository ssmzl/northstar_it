package com.northstar.it.ticket.mapper;

/**
 * 处理人在办工单数量。
 */
public class AssigneeTicketCount {

    private Long assigneeId;
    private Long total;

    public Long getAssigneeId() {
        return assigneeId;
    }

    public void setAssigneeId(Long assigneeId) {
        this.assigneeId = assigneeId;
    }

    public Long getTotal() {
        return total;
    }

    public void setTotal(Long total) {
        this.total = total;
    }
}
