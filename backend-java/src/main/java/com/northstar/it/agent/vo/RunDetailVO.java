package com.northstar.it.agent.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDateTime;

/**
 * 运行详情：输入/输出只保留调用方提供的摘要，不包含完整提示词与密钥。
 */
public record RunDetailVO(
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
        JsonNode input,
        JsonNode output,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime startedAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime finishedAt,
        Integer durationMs,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt) {
}
