package com.northstar.it.agent.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDateTime;

/**
 * 工作流详情：包含图结构（节点与条件边），不包含提示词与密钥。
 */
public record WorkflowDetailVO(
        Long id,
        String code,
        String name,
        String description,
        String status,
        Integer version,
        Integer timeoutSeconds,
        Integer maxRetries,
        JsonNode graphSpec,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime updatedAt) {
}
