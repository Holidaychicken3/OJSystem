package com.ojsystem.common;

/**
 * 健康检查结果。S0 阶段只表达“服务存活”，不涉及数据库、队列等依赖状态。
 */
public record HealthStatus(String status, String app, String version) {

    public static HealthStatus up() {
        return new HealthStatus("UP", AppInfo.ARTIFACT, AppInfo.VERSION);
    }

    /** 手工拼接 JSON，避免 S0 阶段引入 JSON 第三方依赖。 */
    public String toJson() {
        return "{\"status\":\"" + status + "\",\"app\":\"" + app + "\",\"version\":\"" + version + "\"}";
    }
}
