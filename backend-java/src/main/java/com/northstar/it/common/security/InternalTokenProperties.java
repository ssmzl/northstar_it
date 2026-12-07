package com.northstar.it.common.security;

import jakarta.annotation.PostConstruct;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * 内部 API 配置：Python 服务通过 X-Internal-Token 调用 /internal/v1/**。
 * 令牌缺失时应用仍可启动，但所有内部请求按 40101 拒绝，避免本地调试被迫配置密钥。
 */
@Component
@ConfigurationProperties(prefix = "northstar.internal")
public class InternalTokenProperties {

    private static final Logger log = LoggerFactory.getLogger(InternalTokenProperties.class);

    private String token = "";
    private String baseUrl = "http://localhost:8080";

    @PostConstruct
    void warnIfTokenMissing() {
        if (token == null || token.isBlank()) {
            log.warn("INTERNAL_TOKEN 未配置：/internal/v1/** 的所有请求将被拒绝（40101）");
        }
    }

    public String getToken() {
        return token;
    }

    public void setToken(String token) {
        this.token = token;
    }

    public String getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }
}
