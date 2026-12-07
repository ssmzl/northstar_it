package com.northstar.it.ai.dto;

import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 创建会话请求：标题可空，创建后由首条用户消息自动补全。
 */
public class ConversationCreateRequest {

    @Size(max = 200, message = "标题长度不能超过 200")
    private String title;

    @Pattern(regexp = "AUTO|KNOWLEDGE_QA|TICKET_ASSIST", message = "mode 取值非法")
    private String mode = "AUTO";

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }
}
