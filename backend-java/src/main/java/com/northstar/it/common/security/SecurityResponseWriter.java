package com.northstar.it.common.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.northstar.it.common.api.Result;
import com.northstar.it.common.exception.ErrorCode;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.http.MediaType;

/**
 * 安全异常响应：鉴权失败与权限不足也使用统一响应结构。
 */
public final class SecurityResponseWriter {

    private SecurityResponseWriter() {
    }

    public static void write(HttpServletResponse response, ErrorCode errorCode, ObjectMapper objectMapper)
            throws IOException {
        response.setStatus(errorCode.getHttpStatus());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        objectMapper.writeValue(response.getWriter(), Result.failure(errorCode));
    }
}
