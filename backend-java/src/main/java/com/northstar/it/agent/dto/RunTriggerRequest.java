package com.northstar.it.agent.dto;

import jakarta.validation.constraints.Size;
import java.util.Map;

/**
 * 触发运行请求：{@code input} 为业务输入摘要（不含提示词与密钥），bizType/bizId 可选关联业务对象。
 */
public class RunTriggerRequest {

    private Map<String, Object> input;

    @Size(max = 32, message = "bizType 长度不能超过 32")
    private String bizType;

    private Long bizId;

    public Map<String, Object> getInput() {
        return input;
    }

    public void setInput(Map<String, Object> input) {
        this.input = input;
    }

    public String getBizType() {
        return bizType;
    }

    public void setBizType(String bizType) {
        this.bizType = bizType;
    }

    public Long getBizId() {
        return bizId;
    }

    public void setBizId(Long bizId) {
        this.bizId = bizId;
    }
}
