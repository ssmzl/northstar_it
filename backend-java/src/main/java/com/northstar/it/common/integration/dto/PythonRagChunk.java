package com.northstar.it.common.integration.dto;

/**
 * RAG 检索命中切片；content 是切片正文，不含文件路径等内部信息。
 */
public record PythonRagChunk(
        Long documentId,
        String documentTitle,
        Integer chunkIndex,
        Double score,
        String content) {
}
