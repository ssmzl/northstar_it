package com.northstar.it.ai.vo;

/**
 * 回答引用来源，与 Python 返回结构一致。
 */
public record CitationVO(Long documentId, String documentTitle, Integer chunkIndex, Double score) {
}
