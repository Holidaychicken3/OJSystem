package com.ojsystem.common.model;

import java.time.Instant;

/**
 * 题目版本。对应表 problem_version，发布后不可变。
 *
 * @param generatorSource         模式 B 输入生成器源码；导入模式为 null
 * @param referenceSolutionSource 模式 B 参考解源码；导入模式为 null
 * @param checkerSource           校验器源码，两种模式都必须提供
 * @param randomSeed              模式 B 随机种子；导入模式为 null
 */
public record ProblemVersion(
        Long id,
        long problemId,
        int versionNo,
        DataSourceType dataSource,
        String generatorSource,
        String referenceSolutionSource,
        String checkerSource,
        ScriptInfo generatorScript,
        ScriptInfo referenceScript,
        ScriptInfo checkerScript,
        int timeLimitMs,
        int memoryLimitMb,
        int caseCount,
        Long randomSeed,
        String dataHash,
        VersionStatus status,
        boolean checkerCheckPassed,
        Instant checkerCheckedAt,
        boolean healthCheckPassed,
        Instant healthCheckedAt,
        Instant frozenAt,
        long createdBy,
        Instant createdAt,
        Long confirmedBy,
        Instant confirmedAt) {

    /** S5 之前的构造器：视为已发布、无脚本元数据与检查记录。 */
    public ProblemVersion(Long id, long problemId, int versionNo, DataSourceType dataSource,
                          String generatorSource, String referenceSolutionSource,
                          String checkerSource, int timeLimitMs, int memoryLimitMb, int caseCount,
                          Long randomSeed, String dataHash, long createdBy, Instant createdAt,
                          Long confirmedBy, Instant confirmedAt) {
        this(id, problemId, versionNo, dataSource, generatorSource, referenceSolutionSource,
                checkerSource, null, null, null, timeLimitMs, memoryLimitMb, caseCount, randomSeed,
                dataHash, VersionStatus.PUBLISHED, false, null, false, null, null, createdBy,
                createdAt, confirmedBy, confirmedAt);
    }

    public ProblemVersion withStatus(VersionStatus value) {
        return new ProblemVersion(id, problemId, versionNo, dataSource, generatorSource,
                referenceSolutionSource, checkerSource, generatorScript, referenceScript,
                checkerScript, timeLimitMs, memoryLimitMb, caseCount, randomSeed, dataHash,
                value, checkerCheckPassed, checkerCheckedAt, healthCheckPassed, healthCheckedAt,
                frozenAt, createdBy, createdAt, confirmedBy, confirmedAt);
    }

    public ProblemVersion withDataSource(DataSourceType value) {
        return new ProblemVersion(id, problemId, versionNo, value, generatorSource,
                referenceSolutionSource, checkerSource, generatorScript, referenceScript,
                checkerScript, timeLimitMs, memoryLimitMb, caseCount, randomSeed, dataHash,
                status, checkerCheckPassed, checkerCheckedAt, healthCheckPassed, healthCheckedAt,
                frozenAt, createdBy, createdAt, confirmedBy, confirmedAt);
    }

    public ProblemVersion withLimits(int timeLimit, int memoryLimit, Integer cases, Long seed) {
        return new ProblemVersion(id, problemId, versionNo, dataSource, generatorSource,
                referenceSolutionSource, checkerSource, generatorScript, referenceScript,
                checkerScript, timeLimit, memoryLimit, cases == null ? caseCount : cases, seed,
                dataHash, status, checkerCheckPassed, checkerCheckedAt, healthCheckPassed,
                healthCheckedAt, frozenAt, createdBy, createdAt, confirmedBy, confirmedAt);
    }

    public ProblemVersion withScript(ScriptRole role, ScriptInfo info, String source) {
        String generator = generatorSource;
        String reference = referenceSolutionSource;
        String checker = checkerSource;
        ScriptInfo generatorInfo = generatorScript;
        ScriptInfo referenceInfo = referenceScript;
        ScriptInfo checkerInfo = checkerScript;
        switch (role) {
            case GENERATOR -> {
                generator = source;
                generatorInfo = info;
            }
            case REFERENCE -> {
                reference = source;
                referenceInfo = info;
            }
            case CHECKER -> {
                checker = source;
                checkerInfo = info;
            }
        }
        return new ProblemVersion(id, problemId, versionNo, dataSource, generator, reference,
                checker, generatorInfo, referenceInfo, checkerInfo, timeLimitMs, memoryLimitMb,
                caseCount, randomSeed, dataHash, status, checkerCheckPassed, checkerCheckedAt,
                healthCheckPassed, healthCheckedAt, frozenAt, createdBy, createdAt, confirmedBy,
                confirmedAt);
    }

    public ProblemVersion withCheck(boolean checker, Instant checkerAt, boolean health,
                                    Instant healthAt) {
        return new ProblemVersion(id, problemId, versionNo, dataSource, generatorSource,
                referenceSolutionSource, checkerSource, generatorScript, referenceScript,
                checkerScript, timeLimitMs, memoryLimitMb, caseCount, randomSeed, dataHash,
                status, checker, checkerAt, health, healthAt, frozenAt, createdBy, createdAt,
                confirmedBy, confirmedAt);
    }

    public ProblemVersion withFrozen(String hash, Instant at, VersionStatus newStatus) {
        return new ProblemVersion(id, problemId, versionNo, dataSource, generatorSource,
                referenceSolutionSource, checkerSource, generatorScript, referenceScript,
                checkerScript, timeLimitMs, memoryLimitMb, caseCount, randomSeed, hash,
                newStatus, checkerCheckPassed, checkerCheckedAt, healthCheckPassed,
                healthCheckedAt, at, createdBy, createdAt, confirmedBy, confirmedAt);
    }
}
