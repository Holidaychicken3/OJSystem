package com.ojsystem.common.api;

import java.util.List;

/**
 * AI 分析结果信封（FR-A-05）。
 *
 * <p>解析成功时 {@code parseStatus=OK}，{@code defects} 可能为空；
 * 解析失败时 {@code parseStatus=FAILED}，通过 {@code rawText} 保留模型原文供客户端降级展示。</p>
 */
public record AnalysisResultView(
        String parseStatus,
        String summary,
        List<AnalysisDefectView> defects,
        List<String> truncatedFields,
        boolean lineAdjusted,
        String rawText,
        String errorCode,
        String message,
        long generatedAt) {
}
