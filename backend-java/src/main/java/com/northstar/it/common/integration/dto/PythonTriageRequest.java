package com.northstar.it.common.integration.dto;

/**
 * 工单分诊请求。
 */
public record PythonTriageRequest(
        Long ticketId,
        String title,
        String description,
        String type,
        String traceId) {
}
