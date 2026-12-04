package com.ojsystem.common.api;

import java.util.List;

/**
 * 教师讲题分析批次视图（FR-L-06）。
 *
 * @param batchStatus RUNNING / SUCCEEDED / PARTIAL / FAILED / EMPTY
 * @param truncated   是否因单次上限而截断了提交列表
 */
public record TeacherSummaryView(
        long problemId,
        Long problemVersionId,
        String batchStatus,
        boolean truncated,
        long generatedAt,
        List<TeacherSummaryItemView> items) {
}
