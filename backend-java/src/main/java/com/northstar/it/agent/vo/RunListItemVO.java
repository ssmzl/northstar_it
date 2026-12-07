package com.northstar.it.agent.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDateTime;

/**
 * 运行记录列表项。
 */
public record RunListItemVO(
        Long id,
        String runNo,
        String workflowCode,
        String workflowName,
        Integer workflowVersion,
        String triggerType,
        Long triggerUserId,
        String bizType,
        Long bizId,
        String status,
        String currentNode,
        String errorMessage,
        String traceId,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime startedAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime finishedAt,
        Integer durationMs,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt) {
}
