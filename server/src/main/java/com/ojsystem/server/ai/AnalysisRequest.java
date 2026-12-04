package com.ojsystem.server.ai;

/**
 * 一次模型调用的输入。仅包含题面、公开判题摘要与代码，不含学生身份与隐藏用例。
 */
public record AnalysisRequest(
        long submissionId,
        long problemId,
        String systemPrompt,
        String userPrompt) {
}
