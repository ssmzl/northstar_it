package com.northstar.it.ai.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDateTime;

/**
 * 会话列表项 / 详情。
 */
public record ConversationVO(
        Long id,
        String title,
        String mode,
        Integer messageCount,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime lastMessageAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt) {
}
