package com.northstar.it.common.integration.dto;

/**
 * 一条解析后的 SSE 事件行：event 为事件名，data 为原始 data 内容。
 */
public record SseLine(String event, String data) {
}
