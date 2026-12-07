package com.northstar.it.common.integration.dto;

/**
 * Token 用量；供应商未返回时为 null。
 */
public record PythonTokenUsage(Integer prompt, Integer completion) {
}
