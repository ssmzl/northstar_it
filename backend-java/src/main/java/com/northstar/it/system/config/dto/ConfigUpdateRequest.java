package com.northstar.it.system.config.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public class ConfigUpdateRequest {

    @Valid
    @NotEmpty(message = "配置项不能为空")
    private List<Item> items;

    public List<Item> getItems() {
        return items;
    }

    public void setItems(List<Item> items) {
        this.items = items;
    }

    public static class Item {

        @NotBlank(message = "配置键不能为空")
        @Size(max = 128, message = "配置键长度不能超过 128")
        private String configKey;

        @Size(max = 65535, message = "配置值过长")
        private String configValue;

        @Pattern(regexp = "STRING|NUMBER|BOOLEAN|JSON", message = "配置值类型非法")
        private String valueType = "STRING";

        public String getConfigKey() {
            return configKey;
        }

        public void setConfigKey(String configKey) {
            this.configKey = configKey;
        }

        public String getConfigValue() {
            return configValue;
        }

        public void setConfigValue(String configValue) {
            this.configValue = configValue;
        }

        public String getValueType() {
            return valueType;
        }

        public void setValueType(String valueType) {
            this.valueType = valueType;
        }
    }
}
