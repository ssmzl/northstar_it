package com.northstar.it.ai.enums;

/**
 * 异步 AI 任务状态。只有 PENDING / FAILED 允许重新执行。
 */
public enum AiTaskStatus {

    PENDING,
    RUNNING,
    SUCCESS,
    FAILED,
    CANCELED;

    public static boolean executable(String status) {
        return PENDING.name().equals(status) || FAILED.name().equals(status);
    }
}
