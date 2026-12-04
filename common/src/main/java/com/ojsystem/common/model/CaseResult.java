package com.ojsystem.common.model;

/**
 * 单个用例的判定结果。对应表 case_result。
 */
public record CaseResult(
        Long id,
        long judgeRecordId,
        int caseNo,
        CaseResultStatus status,
        long elapsedMs,
        Integer heapPeakMb,
        Integer rssPeakMb,
        String reasonCode) {
}
