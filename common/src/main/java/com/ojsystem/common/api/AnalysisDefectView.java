package com.ojsystem.common.api;

/**
 * AI 分析中的单个缺陷。字段与 FR-A-04 对应：
 * 位置（startLine/endLine）、类型（type）、可能原因（reason）、修改建议（suggestion）。
 *
 * @param snippet 示例片段，最多 5 行；可为 null
 */
public record AnalysisDefectView(
        String type,
        int startLine,
        int endLine,
        String reason,
        String suggestion,
        String snippet) {
}
