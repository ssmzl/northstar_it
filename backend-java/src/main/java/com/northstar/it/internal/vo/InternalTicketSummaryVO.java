package com.northstar.it.internal.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDateTime;

/**
 * 内部 API 工单摘要：只提供给 AI 服务的最小字段集，不含联系方式与内部审计信息。
 */
public record InternalTicketSummaryVO(
        Long id,
        String ticketNo,
        String title,
        String description,
        String type,
        String priority,
        String status,
        String applicantName,
        String assigneeName,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt) {
}
