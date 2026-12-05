package com.northstar.it.common.health;

/**
 * 应用健康状态返回体。
 */
public record HealthInfo(String service, String status, String serverTime) {
}
