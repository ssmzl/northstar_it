package com.northstar.it.ai.vo;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * 工单 AI 建议：content 为结构化 JSON 对象，adopted 表示是否已采纳。
 */
public record SuggestionVO(
        Long id,
        String type,
        JsonNode content,
        BigDecimal confidence,
        boolean adopted,
        @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss") LocalDateTime createdAt) {
}
