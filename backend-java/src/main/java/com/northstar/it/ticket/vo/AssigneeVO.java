package com.northstar.it.ticket.vo;

public class AssigneeVO {

    private final Long id;
    private final String name;
    private final String departmentName;
    private final Long activeTicketCount;

    public AssigneeVO(Long id, String name, String departmentName, Long activeTicketCount) {
        this.id = id;
        this.name = name;
        this.departmentName = departmentName;
        this.activeTicketCount = activeTicketCount;
    }

    public Long getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getDepartmentName() {
        return departmentName;
    }

    public Long getActiveTicketCount() {
        return activeTicketCount;
    }
}
