package com.northstar.it.knowledge.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Python 解析结果回写请求（内部接口，不经过 JWT）。
 * {@code status} 仅允许 PARSED / FAILED，版本与当前文档不一致时忽略。
 */
public class KnowledgeParseResultRequest {

    @NotNull(message = "documentId 不能为空")
    private Long documentId;

    private Integer version;

    @NotBlank(message = "status 不能为空")
    private String status;

    private Integer chunkCount;

    private String parseError;

    public Long getDocumentId() {
        return documentId;
    }

    public void setDocumentId(Long documentId) {
        this.documentId = documentId;
    }

    public Integer getVersion() {
        return version;
    }

    public void setVersion(Integer version) {
        this.version = version;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public Integer getChunkCount() {
        return chunkCount;
    }

    public void setChunkCount(Integer chunkCount) {
        this.chunkCount = chunkCount;
    }

    public String getParseError() {
        return parseError;
    }

    public void setParseError(String parseError) {
        this.parseError = parseError;
    }
}
