package com.ojsystem.common.api;

import java.util.List;
import java.util.Map;

/**
 * 教师教学分析聚合（FR-L-04）。
 *
 * <p>{@code dimension} 取值：PROBLEM / KNOWLEDGE / CLASS。
 * {@code submissionIds} 用于追溯统计口径（FR-L-04.6）。</p>
 */
public record TeachingAnalysisView(
        String dimension,
        long generatedAt,
        String ruleVersion,
        List<Item> items) {

    /** 单个维度值的统计结果。 */
    public record Item(
            String key,
            String label,
            int problemCount,
            int submissionCount,
            int submittedStudents,
            int passedStudents,
            Double passRate,
            int failedStudents,
            Double failureRate,
            double averageElapsedMs,
            Map<String, Integer> errorDistribution,
            List<Long> submissionIds) {
    }
}
