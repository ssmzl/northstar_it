package com.northstar.it.common.integration.dto;

/**
 * 工作流节点执行明细（不含提示词）。
 */
public record PythonChatStep(
        String nodeName,
        String nodeType,
        Integer seq,
        String status,
        Long durationMs,
        Integer tokenUsage) {
}
