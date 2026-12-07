package com.northstar.it.knowledge.dto;

import jakarta.validation.constraints.NotNull;

/**
 * 文档启停请求。
 */
public class KnowledgeDocumentEnabledRequest {

    @NotNull(message = "enabled 不能为空")
    private Boolean enabled;

    public Boolean getEnabled() {
        return enabled;
    }

    public void setEnabled(Boolean enabled) {
        this.enabled = enabled;
    }
}
