package com.ojsystem.common.api;

import java.util.List;

/** 一致性检查或资源体检结果。kind 为 CHECKER 或 HEALTH。 */
public record CheckResultView(
        String kind,
        boolean passed,
        int total,
        int failed,
        Long checkedAtMillis,
        String message,
        List<CaseCheckView> details) {
}
