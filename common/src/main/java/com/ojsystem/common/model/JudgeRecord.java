package com.ojsystem.common.model;

import java.time.Instant;

/**
 * 一次判题执行。对应表 judge_record；重判产生新记录，历史记录保留。
 */
public record JudgeRecord(
        Long id,
        long submissionId,
        long versionId,
        JudgeStatus overallStatus,
        int totalCases,
        int passedCases,
        long elapsedMs,
        Integer heapPeakMb,
        Integer rssPeakMb,
        String errorCode,
        Instant startedAt,
        Instant finishedAt) {
}
