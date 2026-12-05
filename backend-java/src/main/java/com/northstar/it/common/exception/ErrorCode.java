package com.northstar.it.common.exception;

/**
 * 业务错误码，与 docs/api-contracts.md 的错误码表保持一致。
 */
public enum ErrorCode {

    SUCCESS(0, 200, "成功"),
    PARAM_INVALID(40001, 400, "参数校验失败"),
    UNAUTHORIZED(40101, 401, "未登录或令牌无效"),
    TOKEN_EXPIRED(40102, 401, "令牌已过期"),
    FORBIDDEN(40301, 403, "无操作权限"),
    DATA_SCOPE_DENIED(40302, 403, "超出数据权限范围"),
    NOT_FOUND(40401, 404, "资源不存在"),
    METHOD_NOT_ALLOWED(40501, 405, "请求方法不支持"),
    STATE_CONFLICT(40901, 409, "状态冲突"),
    DUPLICATE_KEY(40902, 409, "唯一约束冲突"),
    BUSINESS_RULE_VIOLATION(42201, 422, "业务规则不满足"),
    TOO_MANY_REQUESTS(42901, 429, "请求过于频繁"),
    INTERNAL_ERROR(50000, 500, "系统内部错误"),
    AI_UNAVAILABLE(50301, 503, "AI/Agent 服务不可用"),
    DEPENDENCY_UNAVAILABLE(50302, 503, "依赖服务不可用");

    private final int code;
    private final int httpStatus;
    private final String message;

    ErrorCode(int code, int httpStatus, String message) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.message = message;
    }

    public int getCode() {
        return code;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    public String getMessage() {
        return message;
    }
}
