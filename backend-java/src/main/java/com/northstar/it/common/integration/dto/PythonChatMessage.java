package com.northstar.it.common.integration.dto;

/**
 * 会话消息：role 只允许 user / assistant。
 */
public record PythonChatMessage(String role, String content) {

    public static PythonChatMessage user(String content) {
        return new PythonChatMessage("user", content);
    }

    public static PythonChatMessage assistant(String content) {
        return new PythonChatMessage("assistant", content);
    }
}
