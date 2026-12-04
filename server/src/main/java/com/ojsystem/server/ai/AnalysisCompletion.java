package com.ojsystem.server.ai;

/**
 * 模型调用结果。
 *
 * @param rawText   模型返回的原始文本（未解析）
 * @param modelId   实际使用的模型名；失败时为 null
 * @param elapsedMs 累计耗时（含重试）
 */
public record AnalysisCompletion(String rawText, String modelId, long elapsedMs) {
}
