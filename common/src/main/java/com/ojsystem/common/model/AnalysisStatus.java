package com.ojsystem.common.model;

/** AI 分析任务状态。 */
public enum AnalysisStatus {
    PENDING,
    RUNNING,
    SUCCEEDED,
    PARTIAL,
    FAILED,
    TIMEOUT,
    NOT_APPLICABLE
}
