package com.ojsystem.common.model;

import java.time.Instant;

/**
 * 题目基本信息。对应表 problem。
 *
 * @param status           题目状态；草稿对学生不可见
 * @param currentVersionId 当前发布版本；未发布时为 null
 */
public record Problem(
        Long id,
        String title,
        String statementMd,
        String inputSpec,
        String outputSpec,
        String sampleMd,
        String knowledgePoints,
        String difficulty,
        ProblemStatus status,
        Long currentVersionId,
        long createdBy,
        Instant createdAt,
        Instant updatedAt) {

    /** S5 之前的构造器：状态按是否已有当前版本推断。 */
    public Problem(Long id, String title, String statementMd, String inputSpec, String outputSpec,
                   String sampleMd, String knowledgePoints, String difficulty,
                   Long currentVersionId, long createdBy, Instant createdAt, Instant updatedAt) {
        this(id, title, statementMd, inputSpec, outputSpec, sampleMd, knowledgePoints, difficulty,
                currentVersionId == null ? ProblemStatus.DRAFT : ProblemStatus.PUBLISHED,
                currentVersionId, createdBy, createdAt, updatedAt);
    }

    public Problem withStatus(ProblemStatus value) {
        return new Problem(id, title, statementMd, inputSpec, outputSpec, sampleMd,
                knowledgePoints, difficulty, value, currentVersionId, createdBy, createdAt,
                updatedAt);
    }
}
