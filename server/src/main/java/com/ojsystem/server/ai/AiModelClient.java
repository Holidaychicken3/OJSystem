package com.ojsystem.server.ai;

/** 模型调用入口；生产为 OpenAI 兼容 HTTP，测试可注入替身。 */
public interface AiModelClient {

    AnalysisCompletion complete(AnalysisRequest request);
}
