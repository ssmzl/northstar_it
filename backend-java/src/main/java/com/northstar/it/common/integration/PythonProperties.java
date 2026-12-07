package com.northstar.it.common.integration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Python Agent 服务配置：地址与各场景超时（连接超时全局生效，读取超时按调用场景区分）。
 */
@Component
@ConfigurationProperties(prefix = "northstar.python")
public class PythonProperties {

    private String baseUrl = "http://localhost:8000";
    private int connectTimeoutMs = 3000;
    private int chatTimeoutSeconds = 30;
    private int ragTimeoutSeconds = 5;
    private int indexTimeoutSeconds = 120;
    private int agentTimeoutSeconds = 10;
    private int metadataTimeoutSeconds = 3;

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(int connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    public int getChatTimeoutSeconds() {
        return chatTimeoutSeconds;
    }

    public void setChatTimeoutSeconds(int chatTimeoutSeconds) {
        this.chatTimeoutSeconds = chatTimeoutSeconds;
    }

    public int getRagTimeoutSeconds() {
        return ragTimeoutSeconds;
    }

    public void setRagTimeoutSeconds(int ragTimeoutSeconds) {
        this.ragTimeoutSeconds = ragTimeoutSeconds;
    }

    public int getIndexTimeoutSeconds() {
        return indexTimeoutSeconds;
    }

    public void setIndexTimeoutSeconds(int indexTimeoutSeconds) {
        this.indexTimeoutSeconds = indexTimeoutSeconds;
    }

    public int getAgentTimeoutSeconds() {
        return agentTimeoutSeconds;
    }

    public void setAgentTimeoutSeconds(int agentTimeoutSeconds) {
        this.agentTimeoutSeconds = agentTimeoutSeconds;
    }

    public int getMetadataTimeoutSeconds() {
        return metadataTimeoutSeconds;
    }

    public void setMetadataTimeoutSeconds(int metadataTimeoutSeconds) {
        this.metadataTimeoutSeconds = metadataTimeoutSeconds;
    }
}
