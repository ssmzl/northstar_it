package com.northstar.it.knowledge.vo;

/**
 * 上传响应：只返回文档 ID 与初始解析状态，索引结果异步回调。
 */
public record KnowledgeDocumentUploadVO(Long id, String parseStatus) {
}
