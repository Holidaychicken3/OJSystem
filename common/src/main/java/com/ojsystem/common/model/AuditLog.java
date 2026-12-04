package com.ojsystem.common.model;

import java.time.Instant;

/**
 * 审计日志。对应表 audit_log。
 *
 * @param userId 登录失败等场景可为 null
 */
public record AuditLog(
        Long id,
        Long userId,
        String action,
        String objectType,
        String objectId,
        String sourceAddress,
        String detail,
        Instant createdAt) {
}
