package com.northstar.it.agent.vo;

/**
 * 触发运行响应：异步执行，只返回运行编号供前端轮询。
 */
public record RunTriggerVO(String runNo) {
}
