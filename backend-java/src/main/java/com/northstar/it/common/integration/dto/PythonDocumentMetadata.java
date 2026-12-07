package com.northstar.it.common.integration.dto;

/**
 * 文档索引元数据：与 Python /api/v1/documents/index 的 metadata 字段一致。
 */
public record PythonDocumentMetadata(
        Long documentId,
        String title,
        String docType,
        Long categoryId,
        Integer version,
        Boolean enabled,
        Long uploadedBy,
        String callbackUrl) {
}
