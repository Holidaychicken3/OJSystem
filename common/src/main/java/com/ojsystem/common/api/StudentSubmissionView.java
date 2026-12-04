package com.ojsystem.common.api;

/** 学生提交历史项。 */
public record StudentSubmissionView(
        long submissionId,
        long problemId,
        String problemTitle,
        String status,
        long createdAtMillis,
        Long elapsedMs,
        Integer heapPeakMb,
        Integer rssPeakMb,
        Integer totalCases,
        Integer passedCases) {
}
