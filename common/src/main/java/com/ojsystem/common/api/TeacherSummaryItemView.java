package com.ojsystem.common.api;

import java.util.List;

/**
 * 教师讲题分析中的单条提交结果。
 *
 * @param label         错误类型标签；取第一个缺陷类型，无缺陷时为 UNKNOWN
 * @param evidenceLines 证据行号；无结果时为空列表
 */
public record TeacherSummaryItemView(
        long submissionId,
        Long analysisId,
        String status,
        boolean cached,
        String label,
        String summary,
        List<Integer> evidenceLines,
        String errorCode) {
}
