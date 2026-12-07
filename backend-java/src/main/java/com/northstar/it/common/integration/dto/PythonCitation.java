package com.northstar.it.common.integration.dto;

/**
 * 回答引用来源。
 */
public record PythonCitation(
        Long documentId,
        String documentTitle,
        Integer chunkIndex,
        Double score) {
}
