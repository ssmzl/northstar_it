package com.northstar.it.common.integration.dto;

import java.util.List;

/**
 * 对话请求：mode 用于区分普通问答与工单诊断等场景。
 */
public record PythonChatRequest(
        Long conversationId,
        List<PythonChatMessage> messages,
        PythonUserContext userContext,
        Long ticketId,
        String mode,
        String traceId,
        String runNo) {
}
