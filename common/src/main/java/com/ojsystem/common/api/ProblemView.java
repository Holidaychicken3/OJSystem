package com.ojsystem.common.api;

/** 教师视角的题目视图。时间使用 epoch 毫秒，与现有协议一致。 */
public record ProblemView(
        long id,
        String title,
        String statementMd,
        String inputSpec,
        String outputSpec,
        String sampleMd,
        String knowledgePoints,
        String difficulty,
        String status,
        Long currentVersionId,
        Integer currentVersionNo,
        long createdBy,
        long createdAtMillis,
        long updatedAtMillis) {
}
