package com.northstar.it.common.integration.dto;

import java.util.List;

/**
 * RAG 检索响应体（Python 统一响应中的 data）。
 */
public record PythonRagSearchResponse(List<PythonRagChunk> chunks) {
}
