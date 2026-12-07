package com.northstar.it.internal.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDateTime;

/**
 * 内部 API 工单评论条目。
 */
public record InternalTicketCommentVO(
        Long id,
        String authorName,
        String content,
        boolean internal,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt) {
}
