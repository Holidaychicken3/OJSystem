package com.ojsystem.common.api;

import java.util.List;

/** 题目版本视图。时间使用 epoch 毫秒；脚本只返回元数据，不返回源码。 */
public record VersionView(
        long id,
        long problemId,
        int versionNo,
        String dataSource,
        String status,
        int timeLimitMs,
        int memoryLimitMb,
        int caseCount,
        Long randomSeed,
        String dataHash,
        List<ScriptView> scripts,
        boolean checkerCheckPassed,
        Long checkerCheckedAtMillis,
        boolean healthCheckPassed,
        Long healthCheckedAtMillis,
        Long frozenAtMillis,
        long createdBy,
        long createdAtMillis,
        Long confirmedBy,
        Long confirmedAtMillis) {
}
