package com.ojsystem.common.api;

/** 单用例检查结果。 */
public record CaseCheckView(
        int caseNo,
        boolean passed,
        long elapsedMs,
        Integer rssPeakMb,
        String reason) {
}
