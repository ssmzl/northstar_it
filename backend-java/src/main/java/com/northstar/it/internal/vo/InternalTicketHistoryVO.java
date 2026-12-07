package com.northstar.it.internal.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDateTime;

/**
 * 内部 API 工单历史条目：不含操作人主键等内部标识。
 */
public record InternalTicketHistoryVO(
        String action,
        String fromStatus,
        String toStatus,
        String operatorName,
        String operatorType,
        String remark,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt) {
}
