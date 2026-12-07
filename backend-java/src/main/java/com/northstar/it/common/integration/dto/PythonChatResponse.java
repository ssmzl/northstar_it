package com.northstar.it.common.integration.dto;

import java.util.List;

/**
 * 对话响应：回答可能来自降级路径，degraded=true 时必须提示未命中/服务受限。
 */
public record PythonChatResponse(
        String content,
        List<PythonCitation> citations,
        String modelName,
        Long latencyMs,
        Boolean degraded,
        PythonTokenUsage tokenUsage,
        List<PythonChatStep> steps) {
}
