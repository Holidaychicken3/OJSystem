package com.ojsystem.common.api;

import java.util.List;

/**
 * 学生题目详情。
 *
 * <p>用例只暴露编号与可见标记，不包含输入、期望输出或哈希（FR-S-03.2）。</p>
 */
public record StudentProblemDetail(
        long id,
        String title,
        String statementMd,
        String inputSpec,
        String outputSpec,
        String sampleMd,
        String knowledgePoints,
        String difficulty,
        int timeLimitMs,
        int memoryLimitMb,
        String dataSource,
        List<CaseSummary> cases) {

    /** 用例摘要。 */
    public record CaseSummary(int caseNo, boolean visible) {
    }
}
