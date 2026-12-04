package com.ojsystem.common.api;

/** 教师创建或修改题目的请求体。 */
public record ProblemUpsertRequest(
        String title,
        String statementMd,
        String inputSpec,
        String outputSpec,
        String sampleMd,
        String knowledgePoints,
        String difficulty) {
}
