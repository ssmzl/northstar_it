package com.northstar.it.ai.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDateTime;

/**
 * 会话消息：citations 为存库时的引用来源数组，未命中知识库时为空。
 */
public record MessageVO(
        Long id,
        String role,
        String content,
        JsonNode citations,
        String modelName,
        Integer promptTokens,
        Integer completionTokens,
        Integer latencyMs,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt) {
}
