package com.northstar.it.agent.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import java.time.LocalDateTime;

/**
 * 工作流列表项：不返回 graph_spec，避免列表响应过大。
 */
public record WorkflowVO(
        Long id,
        String code,
        String name,
        String description,
        String status,
        Integer version,
        Integer timeoutSeconds,
        Integer maxRetries,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime updatedAt) {
}
