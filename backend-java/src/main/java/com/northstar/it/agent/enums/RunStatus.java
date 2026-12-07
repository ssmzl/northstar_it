package com.northstar.it.agent.enums;

import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;

/**
 * 运行状态。SUCCESS/FAILED/TIMEOUT/CANCELED 为终态，终态运行的回写一律忽略。
 */
public enum RunStatus {

    PENDING,
    RUNNING,
    SUCCESS,
    FAILED,
    TIMEOUT,
    CANCELED;

    public static RunStatus parse(String value) {
        if (value == null || value.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "status 不能为空");
        }
        try {
            return RunStatus.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.PARAM_INVALID,
                    "status 只能是 PENDING、RUNNING、SUCCESS、FAILED、TIMEOUT、CANCELED");
        }
    }

    public boolean isTerminal() {
        return this == SUCCESS || this == FAILED || this == TIMEOUT || this == CANCELED;
    }

    public static boolean isTerminal(String status) {
        if (status == null || status.isBlank()) {
            return false;
        }
        for (RunStatus value : values()) {
            if (value.name().equalsIgnoreCase(status.trim())) {
                return value.isTerminal();
            }
        }
        return false;
    }
}
