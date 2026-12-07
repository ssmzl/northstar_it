package com.northstar.it.agent.enums;

import com.northstar.it.common.exception.BizException;
import com.northstar.it.common.exception.ErrorCode;

/**
 * 工作流状态。合法流转：DRAFT → PUBLISHED → DISABLED → PUBLISHED。
 */
public enum WorkflowStatus {

    DRAFT,
    PUBLISHED,
    DISABLED;

    public static WorkflowStatus parse(String value) {
        if (value == null || value.isBlank()) {
            throw new BizException(ErrorCode.PARAM_INVALID, "status 不能为空");
        }
        try {
            return WorkflowStatus.valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            throw new BizException(ErrorCode.PARAM_INVALID, "status 只能是 DRAFT、PUBLISHED、DISABLED");
        }
    }

    /**
     * 是否允许从当前状态流转到目标状态；同状态视为非法，避免无意义的状态变更。
     */
    public boolean canTransitionTo(WorkflowStatus target) {
        return switch (this) {
            case DRAFT -> target == PUBLISHED;
            case PUBLISHED -> target == DISABLED;
            case DISABLED -> target == PUBLISHED;
        };
    }
}
