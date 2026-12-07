package com.northstar.it.common.integration.dto;

/**
 * 工单分诊建议：只是建议，采纳前不得修改工单。
 */
public record PythonTriageResponse(
        String suggestedType,
        String suggestedPriority,
        String issueCategory,
        Double confidence,
        String reason,
        String modelName,
        Long latencyMs,
        Boolean degraded) {
}
