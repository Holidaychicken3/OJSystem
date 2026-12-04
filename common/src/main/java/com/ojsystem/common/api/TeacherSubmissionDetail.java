package com.ojsystem.common.api;

import java.util.List;

/** 教师提交详情：包含代码与隐藏用例的输入/期望输出。 */
public record TeacherSubmissionDetail(
        TeacherSubmissionView submission,
        String code,
        List<HiddenCaseView> cases) {

    public record HiddenCaseView(
            int caseNo,
            String status,
            long elapsedMs,
            Integer heapPeakMb,
            Integer rssPeakMb,
            String reasonCode,
            String inputText,
            String expectedOutput) {
    }
}
