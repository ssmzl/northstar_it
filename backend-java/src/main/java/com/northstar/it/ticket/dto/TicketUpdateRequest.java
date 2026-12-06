package com.northstar.it.ticket.dto;

import jakarta.validation.constraints.Size;

/**
 * 编辑工单：申请人可改标题/描述/类型，工程师可改优先级/问题分类，服务层按权限裁剪。
 */
public class TicketUpdateRequest {

    @Size(min = 10, max = 200, message = "标题长度需在 10-200 之间")
    private String title;

    @Size(min = 10, max = 5000, message = "问题描述长度需在 10-5000 之间")
    private String description;

    private String type;
    private String priority;

    @Size(max = 64, message = "问题分类长度不能超过 64")
    private String issueCategory;

    private Integer expectedVersion;

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }

    public String getType() {
        return type;
    }

    public void setType(String type) {
        this.type = type;
    }

    public String getPriority() {
        return priority;
    }

    public void setPriority(String priority) {
        this.priority = priority;
    }

    public String getIssueCategory() {
        return issueCategory;
    }

    public void setIssueCategory(String issueCategory) {
        this.issueCategory = issueCategory;
    }

    public Integer getExpectedVersion() {
        return expectedVersion;
    }

    public void setExpectedVersion(Integer expectedVersion) {
        this.expectedVersion = expectedVersion;
    }
}
