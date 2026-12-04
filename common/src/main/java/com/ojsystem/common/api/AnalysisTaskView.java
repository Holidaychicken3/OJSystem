package com.ojsystem.common.api;

/**
 * 学生分析任务视图。
 *
 * @param status    PENDING / RUNNING / SUCCEEDED / FAILED / TIMEOUT
 * @param cached    为 true 表示直接复用了已有成功结果，未新增模型调用
 * @param createdAt 任务创建时间（epoch 毫秒）
 * @param elapsedMs 模型调用耗时；未开始或失败为 0
 * @param result    成功结果或解析失败降级结果；其余状态为 null
 */
public record AnalysisTaskView(
        long analysisId,
        long submissionId,
        String status,
        boolean cached,
        long createdAt,
        long elapsedMs,
        String modelId,
        String errorCode,
        AnalysisResultView result) {
}
