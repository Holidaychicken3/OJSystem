package com.ojsystem.server.dao;

import com.ojsystem.common.model.AiAnalysis;
import com.ojsystem.common.model.AnalysisStatus;
import com.ojsystem.common.model.AnalysisType;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.Jdbc;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * AI 分析记录访问。缓存键唯一：
 * 学生分析为「提交编号 + 代码哈希」，教学总结为「题目版本 + 提交编号 + 代码哈希」。
 *
 * <p>队列状态复用 {@code ai_analysis.status}：PENDING → RUNNING → SUCCEEDED/FAILED/TIMEOUT。</p>
 */
public final class AnalysisDao {

    private static final String COLUMNS =
            "id, submission_id, problem_version_id, code_hash, analysis_type, cache_key,"
                    + " result_json, model_id, elapsed_ms, status, created_at";

    private final ConnectionProvider provider;

    public AnalysisDao(ConnectionProvider provider) {
        this.provider = provider;
    }

    /** 保存分析结果；缓存键已存在时直接返回旧记录，不重复写入。 */
    public AiAnalysis save(AiAnalysis analysis) {
        Optional<AiAnalysis> existing = findByCacheKey(analysis.cacheKey());
        if (existing.isPresent()) {
            return existing.get();
        }
        Instant createdAt = analysis.createdAt() == null ? Instant.now() : analysis.createdAt();
        return Jdbc.withConnection(provider, connection -> {
            long id = Jdbc.insert(connection,
                    "INSERT INTO ai_analysis (submission_id, problem_version_id, code_hash,"
                            + " analysis_type, cache_key, result_json, model_id, elapsed_ms, status,"
                            + " created_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    statement -> {
                        statement.setLong(1, analysis.submissionId());
                        statement.setObject(2, analysis.problemVersionId(), Types.BIGINT);
                        statement.setString(3, analysis.codeHash());
                        statement.setString(4, analysis.analysisType().name());
                        statement.setString(5, analysis.cacheKey());
                        statement.setString(6, analysis.resultJson());
                        statement.setString(7, analysis.modelId());
                        statement.setLong(8, analysis.elapsedMs());
                        statement.setString(9, analysis.status().name());
                        Jdbc.setInstant(statement, 10, createdAt);
                    });
            return new AiAnalysis(id, analysis.submissionId(), analysis.problemVersionId(),
                    analysis.codeHash(), analysis.analysisType(), analysis.cacheKey(),
                    analysis.resultJson(), analysis.modelId(), analysis.elapsedMs(),
                    analysis.status(), createdAt);
        });
    }

    /**
     * 插入 PENDING 任务；缓存键已存在时不抛错，返回已存在行（S7-D4）。
     */
    public AiAnalysis insertPending(long submissionId, Long problemVersionId, String codeHash,
                                    AnalysisType analysisType, String cacheKey,
                                    Instant createdAt) {
        Optional<AiAnalysis> existing = findByCacheKey(cacheKey);
        if (existing.isPresent()) {
            return existing.get();
        }
        Instant at = createdAt == null ? Instant.now() : createdAt;
        Jdbc.withConnection(provider, connection -> Jdbc.update(connection,
                "INSERT INTO ai_analysis (submission_id, problem_version_id, code_hash,"
                        + " analysis_type, cache_key, result_json, model_id, elapsed_ms, status,"
                        + " created_at) VALUES (?, ?, ?, ?, ?, NULL, NULL, 0, ?, ?)"
                        + " ON DUPLICATE KEY UPDATE id = id",
                statement -> {
                    statement.setLong(1, submissionId);
                    statement.setObject(2, problemVersionId, Types.BIGINT);
                    statement.setString(3, codeHash);
                    statement.setString(4, analysisType.name());
                    statement.setString(5, cacheKey);
                    statement.setString(6, AnalysisStatus.PENDING.name());
                    Jdbc.setInstant(statement, 7, at);
                }));
        return findByCacheKey(cacheKey)
                .orElseThrow(() -> new IllegalStateException("分析任务插入后未找到：" + cacheKey));
    }

    /**
     * 领取最多 {@code limit} 条 PENDING 任务。并发领取时只有条件更新成功者获得任务。
     */
    public List<AiAnalysis> claimNextPending(int limit) {
        if (limit <= 0) {
            return List.of();
        }
        return Jdbc.withConnection(provider, connection -> {
            List<AiAnalysis> pending = new ArrayList<>();
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + COLUMNS + " FROM ai_analysis WHERE status = ?"
                            + " ORDER BY id LIMIT ?")) {
                statement.setString(1, AnalysisStatus.PENDING.name());
                statement.setInt(2, limit);
                try (ResultSet resultSet = statement.executeQuery()) {
                    while (resultSet.next()) {
                        pending.add(map(resultSet));
                    }
                }
            }
            List<AiAnalysis> claimed = new ArrayList<>();
            for (AiAnalysis analysis : pending) {
                int updated = Jdbc.update(connection,
                        "UPDATE ai_analysis SET status = ? WHERE id = ? AND status = ?",
                        statement -> {
                            statement.setString(1, AnalysisStatus.RUNNING.name());
                            statement.setLong(2, analysis.id());
                            statement.setString(3, AnalysisStatus.PENDING.name());
                        });
                if (updated == 1) {
                    claimed.add(withStatus(analysis, AnalysisStatus.RUNNING));
                }
            }
            return claimed;
        });
    }

    public void markSucceeded(long id, String resultJson, String modelId, long elapsedMs) {
        updateTerminal(id, AnalysisStatus.SUCCEEDED, resultJson, modelId, elapsedMs);
    }

    public void markFailed(long id, String resultJson, long elapsedMs) {
        updateTerminal(id, AnalysisStatus.FAILED, resultJson, null, elapsedMs);
    }

    public void markTimeout(long id, String resultJson, long elapsedMs) {
        updateTerminal(id, AnalysisStatus.TIMEOUT, resultJson, null, elapsedMs);
    }

    private void updateTerminal(long id, AnalysisStatus status, String resultJson, String modelId,
                                long elapsedMs) {
        Jdbc.withConnection(provider, connection -> Jdbc.update(connection,
                "UPDATE ai_analysis SET status = ?, result_json = ?, model_id = ?, elapsed_ms = ?"
                        + " WHERE id = ?",
                statement -> {
                    statement.setString(1, status.name());
                    statement.setString(2, resultJson);
                    statement.setString(3, modelId);
                    statement.setLong(4, elapsedMs);
                    statement.setLong(5, id);
                }));
    }

    /** FAILED/TIMEOUT 手动重试：重置为 PENDING，保留 created_at。 */
    public boolean resetForRetry(long id) {
        return Jdbc.withConnection(provider, connection -> Jdbc.update(connection,
                "UPDATE ai_analysis SET status = ?, result_json = NULL, model_id = NULL, elapsed_ms = 0"
                        + " WHERE id = ? AND status IN (?, ?)",
                statement -> {
                    statement.setString(1, AnalysisStatus.PENDING.name());
                    statement.setLong(2, id);
                    statement.setString(3, AnalysisStatus.FAILED.name());
                    statement.setString(4, AnalysisStatus.TIMEOUT.name());
                }) == 1);
    }

    /** 服务启动时把崩溃遗留的 RUNNING 放回队列（S7-D14）。 */
    public int resetRunningToPending() {
        return Jdbc.withConnection(provider, connection -> Jdbc.update(connection,
                "UPDATE ai_analysis SET status = ? WHERE status = ?",
                statement -> {
                    statement.setString(1, AnalysisStatus.PENDING.name());
                    statement.setString(2, AnalysisStatus.RUNNING.name());
                }));
    }

    public Optional<AiAnalysis> findById(long id) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + COLUMNS + " FROM ai_analysis WHERE id = ?")) {
                statement.setLong(1, id);
                try (ResultSet resultSet = statement.executeQuery()) {
                    return resultSet.next() ? Optional.of(map(resultSet)) : Optional.empty();
                }
            }
        });
    }

    public Optional<AiAnalysis> findLatestBySubmission(long submissionId, AnalysisType type) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + COLUMNS + " FROM ai_analysis"
                            + " WHERE submission_id = ? AND analysis_type = ?"
                            + " ORDER BY id DESC LIMIT 1")) {
                statement.setLong(1, submissionId);
                statement.setString(2, type.name());
                try (ResultSet resultSet = statement.executeQuery()) {
                    return resultSet.next() ? Optional.of(map(resultSet)) : Optional.empty();
                }
            }
        });
    }

    public List<AiAnalysis> findByVersionAndType(long problemVersionId, AnalysisType type) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + COLUMNS + " FROM ai_analysis"
                            + " WHERE problem_version_id = ? AND analysis_type = ?"
                            + " ORDER BY submission_id, id")) {
                statement.setLong(1, problemVersionId);
                statement.setString(2, type.name());
                try (ResultSet resultSet = statement.executeQuery()) {
                    List<AiAnalysis> analyses = new ArrayList<>();
                    while (resultSet.next()) {
                        analyses.add(map(resultSet));
                    }
                    return analyses;
                }
            }
        });
    }

    public Optional<AiAnalysis> findByCacheKey(String cacheKey) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + COLUMNS + " FROM ai_analysis WHERE cache_key = ?")) {
                statement.setString(1, cacheKey);
                try (ResultSet resultSet = statement.executeQuery()) {
                    return resultSet.next() ? Optional.of(map(resultSet)) : Optional.empty();
                }
            }
        });
    }

    public List<AiAnalysis> findBySubmission(long submissionId) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + COLUMNS
                            + " FROM ai_analysis WHERE submission_id = ? ORDER BY id")) {
                statement.setLong(1, submissionId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    List<AiAnalysis> analyses = new ArrayList<>();
                    while (resultSet.next()) {
                        analyses.add(map(resultSet));
                    }
                    return analyses;
                }
            }
        });
    }

    private static AiAnalysis withStatus(AiAnalysis analysis, AnalysisStatus status) {
        return new AiAnalysis(analysis.id(), analysis.submissionId(), analysis.problemVersionId(),
                analysis.codeHash(), analysis.analysisType(), analysis.cacheKey(),
                analysis.resultJson(), analysis.modelId(), analysis.elapsedMs(), status,
                analysis.createdAt());
    }

    private static AiAnalysis map(ResultSet resultSet) throws SQLException {
        long version = resultSet.getLong("problem_version_id");
        Long problemVersionId = resultSet.wasNull() ? null : version;
        return new AiAnalysis(
                resultSet.getLong("id"),
                resultSet.getLong("submission_id"),
                problemVersionId,
                resultSet.getString("code_hash"),
                AnalysisType.valueOf(resultSet.getString("analysis_type")),
                resultSet.getString("cache_key"),
                resultSet.getString("result_json"),
                resultSet.getString("model_id"),
                resultSet.getLong("elapsed_ms"),
                AnalysisStatus.valueOf(resultSet.getString("status")),
                Jdbc.getInstant(resultSet, "created_at"));
    }
}
