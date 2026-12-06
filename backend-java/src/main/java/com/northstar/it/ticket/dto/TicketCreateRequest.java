package com.northstar.it.ticket.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class TicketCreateRequest {

    @NotBlank(message = "标题不能为空")
    @Size(min = 10, max = 200, message = "标题长度需在 10-200 之间")
    private String title;

    @NotBlank(message = "问题描述不能为空")
    @Size(min = 10, max = 5000, message = "问题描述长度需在 10-5000 之间")
    private String description;

    @NotNull(message = "工单类型不能为空")
    private String type;

    private String priority;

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
}
