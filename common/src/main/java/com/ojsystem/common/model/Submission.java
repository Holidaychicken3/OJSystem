package com.ojsystem.common.model;

import java.time.Instant;

/**
 * 一次学生提交。对应表 submission。
 *
 * @param codeHash SHA-256，用于缓存键与 10 秒重复提交判定
 */
public record Submission(
        Long id,
        long studentId,
        long problemId,
        long versionId,
        String code,
        String codeHash,
        String language,
        JudgeStatus status,
        Instant createdAt,
        Instant updatedAt) {
}
