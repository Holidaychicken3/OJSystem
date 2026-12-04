package com.ojsystem.common.api;

/** 教师提交记录列表项。 */
public record TeacherSubmissionView(
        long submissionId,
        String studentAccount,
        String studentName,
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
