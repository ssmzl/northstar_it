package com.northstar.it.common.integration.dto;

import java.util.Map;

/**
 * 工作流触发请求：Java 只传业务输入与回调地址，图谱与提示词由 Python 侧管理。
 */
public record PythonAgentRunRequest(
        String workflowCode,
        Map<String, Object> input,
        PythonUserContext userContext,
        String traceId,
        String runNo,
        String callbackUrl,
        Integer timeoutSeconds) {
}
