package com.ojsystem.common.api;

import java.util.List;

/**
 * 提交结果查询响应。
 *
 * <p>刻意不包含源码、用例输入与期望输出，避免泄露隐藏用例（FR-S-06.3）。</p>
 */
public record SubmissionResultResponse(
        long submissionId,
        String status,
        Long elapsedMs,
        Integer heapPeakMb,
        Integer rssPeakMb,
        String errorCode,
        Integer totalCases,
        Integer passedCases,
        String compileMessage,
        List<CaseView> cases) {

    /** 单个用例的可见视图。 */
    public record CaseView(
            int caseNo,
            String status,
            long elapsedMs,
            Integer heapPeakMb,
            Integer rssPeakMb,
            String reasonCode) {
    }
}
