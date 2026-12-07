package com.northstar.it.knowledge.vo;

/**
 * 检索命中项：snippet 为切片正文截断，不含文件路径等内部信息。
 */
public record KnowledgeSearchItemVO(
        Long documentId,
        String documentTitle,
        Integer chunkIndex,
        Double score,
        String snippet) {
}
