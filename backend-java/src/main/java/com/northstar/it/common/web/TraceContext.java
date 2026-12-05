package com.northstar.it.common.web;

import java.util.UUID;
import org.slf4j.MDC;

/**
 * 请求追踪标识：写入 MDC 供日志使用，并回写到统一响应体。
 */
public final class TraceContext {

    public static final String MDC_KEY = "traceId";
    public static final String HEADER = "X-Trace-Id";

    private static final int MAX_LENGTH = 64;
    private static final String ALLOWED_PATTERN = "[A-Za-z0-9_.-]+";

    private TraceContext() {
    }

    public static String currentTraceId() {
        String traceId = MDC.get(MDC_KEY);
        return traceId == null ? "" : traceId;
    }

    /**
     * 校验调用方传入的 traceId；缺失或格式非法时生成新的标识，避免日志注入。
     */
    public static String resolveIncoming(String headerValue) {
        if (headerValue == null || headerValue.isBlank()) {
            return generate();
        }
        String value = headerValue.trim();
        if (value.length() > MAX_LENGTH || !value.matches(ALLOWED_PATTERN)) {
            return generate();
        }
        return value;
    }

    public static String generate() {
        return UUID.randomUUID().toString().replace("-", "");
    }
}
