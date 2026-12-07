package com.northstar.it.common.integration.dto;

import java.util.List;

/**
 * RAG 检索请求。
 */
public record PythonRagSearchRequest(
        String query,
        Integer topK,
        List<Long> categoryIds,
        Double scoreThreshold) {
}
