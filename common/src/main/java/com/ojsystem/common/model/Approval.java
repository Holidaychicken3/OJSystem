package com.ojsystem.common.model;

import java.time.Instant;

/**
 * 高风险动作的审批记录。对应表 approval。
 */
public record Approval(
        Long id,
        ApprovalAction action,
        String objectType,
        long objectId,
        Integer objectVersion,
        long operatorId,
        Instant operatedAt,
        String conclusion,
        String comment) {
}
