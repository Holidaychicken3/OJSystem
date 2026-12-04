package com.ojsystem.common.model;

import java.time.Instant;

/**
 * AI 分析记录。对应表 ai_analysis。
 *
 * @param cacheKey 学生分析为「提交编号 + 代码哈希」；教学总结为「题目版本 + 提交编号 + 代码哈希」
 */
public record AiAnalysis(
        Long id,
        long submissionId,
        Long problemVersionId,
        String codeHash,
        AnalysisType analysisType,
        String cacheKey,
        String resultJson,
        String modelId,
        long elapsedMs,
        AnalysisStatus status,
        Instant createdAt) {
}
