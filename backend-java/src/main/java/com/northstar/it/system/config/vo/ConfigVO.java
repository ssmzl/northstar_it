package com.northstar.it.system.config.vo;

import java.time.LocalDateTime;

public class ConfigVO {

    private final String configKey;
    private final String configValue;
    private final String valueType;
    private final String description;
    private final LocalDateTime updatedAt;

    public ConfigVO(String configKey, String configValue, String valueType, String description,
            LocalDateTime updatedAt) {
        this.configKey = configKey;
        this.configValue = configValue;
        this.valueType = valueType;
        this.description = description;
        this.updatedAt = updatedAt;
    }

    public String getConfigKey() {
        return configKey;
    }

    public String getConfigValue() {
        return configValue;
    }

    public String getValueType() {
        return valueType;
    }

    public String getDescription() {
        return description;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
}
