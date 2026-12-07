package com.northstar.it.knowledge.domain;

/**
 * 文档解析状态：UPLOADED → PARSING →（Python 回调）PARSED / FAILED。
 */
public enum DocumentParseStatus {

    UPLOADED,
    PARSING,
    PARSED,
    FAILED;

    public static DocumentParseStatus from(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return valueOf(value.trim().toUpperCase());
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }
}
