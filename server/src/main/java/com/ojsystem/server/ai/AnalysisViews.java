package com.ojsystem.server.ai;

import com.ojsystem.common.api.AnalysisResultView;
import com.ojsystem.common.api.AnalysisTaskView;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.model.AiAnalysis;

/** AI 分析记录到协议视图的转换。 */
public final class AnalysisViews {

    public static AnalysisTaskView task(AiAnalysis analysis, boolean cached) {
        AnalysisResultView result = result(analysis.resultJson());
        return new AnalysisTaskView(
                analysis.id(),
                analysis.submissionId(),
                analysis.status().name(),
                cached,
                analysis.createdAt() == null ? 0L : analysis.createdAt().toEpochMilli(),
                analysis.elapsedMs(),
                analysis.modelId(),
                result == null ? null : result.errorCode(),
                result);
    }

    public static AnalysisResultView result(String resultJson) {
        if (resultJson == null || resultJson.isBlank()) {
            return null;
        }
        try {
            return Json.read(resultJson, AnalysisResultView.class);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private AnalysisViews() {
    }
}
