package com.ojsystem.server.dao;

import com.ojsystem.common.model.Approval;
import com.ojsystem.common.model.DataSourceType;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemStatus;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.ScriptInfo;
import com.ojsystem.common.model.TestCase;
import com.ojsystem.common.model.VersionStatus;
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
 * 题目、题目版本与测试用例访问。
 *
 * <p>事务边界：发布版本、替换用例、发布草稿版本均在同一事务内完成多表写入。</p>
 */
public final class ProblemDao {

    private static final String PROBLEM_COLUMNS =
            "id, title, statement_md, input_spec, output_spec, sample_md, knowledge_points,"
                    + " difficulty, status, current_version_id, created_by, created_at, updated_at";

    private static final String VERSION_COLUMNS =
            "id, problem_id, version_no, data_source, status, generator_source,"
                    + " reference_solution_source, checker_source, generator_file_name,"
                    + " generator_size_bytes, generator_sha256, reference_file_name,"
                    + " reference_size_bytes, reference_sha256, checker_file_name,"
                    + " checker_size_bytes, checker_sha256, time_limit_ms, memory_limit_mb,"
                    + " case_count, random_seed, data_hash, checker_checked_at,"
                    + " checker_check_passed, health_checked_at, health_check_passed, frozen_at,"
                    + " created_by, created_at, confirmed_by, confirmed_at";

    private static final String CASE_COLUMNS =
            "id, version_id, case_no, input_text, expected_output, source, input_hash, expected_hash";

    private final ConnectionProvider provider;

    public ProblemDao(ConnectionProvider provider) {
        this.provider = provider;
    }

    public Problem insert(Problem problem) {
        Instant now = Instant.now();
        Instant createdAt = problem.createdAt() == null ? now : problem.createdAt();
        Instant updatedAt = problem.updatedAt() == null ? createdAt : problem.updatedAt();
        ProblemStatus status = problem.status() == null ? ProblemStatus.DRAFT : problem.status();
        return Jdbc.withConnection(provider, connection -> {
            long id = Jdbc.insert(connection,
                    "INSERT INTO problem (title, statement_md, input_spec, output_spec, sample_md,"
                            + " knowledge_points, difficulty, status, current_version_id, created_by,"
                            + " created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    statement -> {
                        statement.setString(1, problem.title());
                        statement.setString(2, problem.statementMd());
                        statement.setString(3, problem.inputSpec());
                        statement.setString(4, problem.outputSpec());
                        statement.setString(5, problem.sampleMd());
                        statement.setString(6, problem.knowledgePoints());
                        statement.setString(7, problem.difficulty());
                        statement.setString(8, status.name());
                        statement.setObject(9, problem.currentVersionId(), Types.BIGINT);
                        statement.setLong(10, problem.createdBy());
                        Jdbc.setInstant(statement, 11, createdAt);
                        Jdbc.setInstant(statement, 12, updatedAt);
                    });
            return new Problem(id, problem.title(), problem.statementMd(), problem.inputSpec(),
                    problem.outputSpec(), problem.sampleMd(), problem.knowledgePoints(),
                    problem.difficulty(), status, problem.currentVersionId(), problem.createdBy(),
                    createdAt, updatedAt);
        });
    }

    /** 修改题目基本信息；不改变状态与当前版本。 */
    public boolean update(Problem problem) {
        Instant updatedAt = problem.updatedAt() == null ? Instant.now() : problem.updatedAt();
        return Jdbc.withConnection(provider, connection -> Jdbc.update(connection,
                "UPDATE problem SET title = ?, statement_md = ?, input_spec = ?, output_spec = ?,"
                        + " sample_md = ?, knowledge_points = ?, difficulty = ?, updated_at = ?"
                        + " WHERE id = ?",
                statement -> {
                    statement.setString(1, problem.title());
                    statement.setString(2, problem.statementMd());
                    statement.setString(3, problem.inputSpec());
                    statement.setString(4, problem.outputSpec());
                    statement.setString(5, problem.sampleMd());
                    statement.setString(6, problem.knowledgePoints());
                    statement.setString(7, problem.difficulty());
                    Jdbc.setInstant(statement, 8, updatedAt);
                    statement.setLong(9, problem.id());
                }) == 1);
    }

    /**
     * 插入草稿版本（S5 向导）。用例在后续导入/生成时写入。
     */
    public ProblemVersion insertDraftVersion(ProblemVersion version) {
        Instant now = Instant.now();
        Instant createdAt = version.createdAt() == null ? now : version.createdAt();
        VersionStatus status = version.status() == null ? VersionStatus.DRAFT : version.status();
        return Jdbc.withConnection(provider, connection -> {
            long id = Jdbc.insert(connection,
                    "INSERT INTO problem_version (problem_id, version_no, data_source, status,"
                            + " generator_source, reference_solution_source, checker_source,"
                            + " generator_file_name, generator_size_bytes, generator_sha256,"
                            + " reference_file_name, reference_size_bytes, reference_sha256,"
                            + " checker_file_name, checker_size_bytes, checker_sha256,"
                            + " time_limit_ms, memory_limit_mb, case_count, random_seed, data_hash,"
                            + " checker_checked_at, checker_check_passed, health_checked_at,"
                            + " health_check_passed, frozen_at, created_by, created_at,"
                            + " confirmed_by, confirmed_at)"
                            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,"
                            + " ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    statement -> bindVersion(statement, version, createdAt, status));
            return new ProblemVersion(id, version.problemId(), version.versionNo(),
                    version.dataSource(), version.generatorSource(),
                    version.referenceSolutionSource(), version.checkerSource(),
                    version.generatorScript(), version.referenceScript(),
                    version.checkerScript(), version.timeLimitMs(), version.memoryLimitMb(),
                    version.caseCount(), version.randomSeed(), version.dataHash(), status,
                    version.checkerCheckPassed(), version.checkerCheckedAt(),
                    version.healthCheckPassed(), version.healthCheckedAt(), version.frozenAt(),
                    version.createdBy(), createdAt, version.confirmedBy(),
                    version.confirmedAt());
        });
    }

    /**
     * 更新草稿版本的可变列；仅当数据库状态仍为 DRAFT 时生效。
     * 返回 false 表示版本已固化/发布或不存在。
     */
    public boolean updateVersion(ProblemVersion version) {
        Instant createdAt = version.createdAt() == null ? Instant.now() : version.createdAt();
        VersionStatus status = version.status() == null ? VersionStatus.DRAFT : version.status();
        return Jdbc.withConnection(provider, connection -> Jdbc.update(connection,
                "UPDATE problem_version SET problem_id = ?, version_no = ?, data_source = ?,"
                        + " status = ?, generator_source = ?, reference_solution_source = ?,"
                        + " checker_source = ?, generator_file_name = ?, generator_size_bytes = ?,"
                        + " generator_sha256 = ?, reference_file_name = ?,"
                        + " reference_size_bytes = ?, reference_sha256 = ?, checker_file_name = ?,"
                        + " checker_size_bytes = ?, checker_sha256 = ?, time_limit_ms = ?,"
                        + " memory_limit_mb = ?, case_count = ?, random_seed = ?, data_hash = ?,"
                        + " checker_checked_at = ?, checker_check_passed = ?, health_checked_at = ?,"
                        + " health_check_passed = ?, frozen_at = ?, created_by = ?, created_at = ?,"
                        + " confirmed_by = ?, confirmed_at = ? WHERE id = ? AND status = 'DRAFT'",
                statement -> {
                    bindVersion(statement, version, createdAt, status);
                    statement.setLong(31, version.id());
                }) == 1);
    }

    /** 固化后重新编辑：CHECKED -> DRAFT，保留用例与脚本，清空哈希与固化时间。 */
    public boolean reopenVersion(long versionId) {
        return Jdbc.withConnection(provider, connection -> Jdbc.update(connection,
                "UPDATE problem_version SET status = 'DRAFT', data_hash = NULL, frozen_at = NULL"
                        + " WHERE id = ? AND status = 'CHECKED'",
                statement -> statement.setLong(1, versionId)) == 1);
    }

    /** 清空检查与固化标记；用于数据或脚本变化后强制重新检查。 */
    public boolean resetChecks(long versionId) {
        return Jdbc.withConnection(provider, connection -> Jdbc.update(connection,
                "UPDATE problem_version SET checker_check_passed = 0, checker_checked_at = NULL,"
                        + " health_check_passed = 0, health_checked_at = NULL, data_hash = NULL,"
                        + " frozen_at = NULL, status = 'DRAFT' WHERE id = ? AND status = 'DRAFT'",
                statement -> statement.setLong(1, versionId)) == 1);
    }

    /**
     * 原子替换版本用例：删除旧用例、批量插入新用例、同步 case_count。
     * 仅允许 DRAFT 版本；任一步失败全部回滚。
     */
    public void replaceTestCases(long versionId, List<TestCase> cases, int caseCount) {
        Jdbc.inTransaction(provider, connection -> {
            Jdbc.update(connection, "DELETE FROM test_case WHERE version_id = ?",
                    statement -> statement.setLong(1, versionId));
            insertCases(connection, versionId, cases);
            int updated = Jdbc.update(connection,
                    "UPDATE problem_version SET case_count = ? WHERE id = ? AND status = 'DRAFT'",
                    statement -> {
                        statement.setInt(1, caseCount);
                        statement.setLong(2, versionId);
                    });
            if (updated != 1) {
                throw new SQLException("版本不存在或已固化，用例替换失败：" + versionId);
            }
            return null;
        });
    }

    /**
     * 发布草稿版本：版本置 PUBLISHED、题目指向该版本、写入审批记录，同一事务。
     */
    public void publishDraftVersion(long versionId, long problemId, long confirmedBy,
                                    Instant confirmedAt, Approval approval) {
        Jdbc.inTransaction(provider, connection -> {
            int updated = Jdbc.update(connection,
                    "UPDATE problem_version SET status = 'PUBLISHED', confirmed_by = ?,"
                            + " confirmed_at = ? WHERE id = ? AND status = 'CHECKED'",
                    statement -> {
                        statement.setLong(1, confirmedBy);
                        Jdbc.setInstant(statement, 2, confirmedAt);
                        statement.setLong(3, versionId);
                    });
            if (updated != 1) {
                throw new SQLException("版本未处于可发布状态：" + versionId);
            }
            int problemUpdated = Jdbc.update(connection,
                    "UPDATE problem SET status = 'PUBLISHED', current_version_id = ?, updated_at = ?"
                            + " WHERE id = ?",
                    statement -> {
                        statement.setLong(1, versionId);
                        Jdbc.setInstant(statement, 2, confirmedAt);
                        statement.setLong(3, problemId);
                    });
            if (problemUpdated != 1) {
                throw new SQLException("题目不存在，发布失败：" + problemId);
            }
            if (approval != null) {
                insertApproval(connection, approval);
            }
            return null;
        });
    }

    /**
     * 发布一个题目版本（S4 兼容路径）：插入版本、批量插入用例、更新题目当前版本、写入审批记录。
     *
     * @param approval 可为 null；非空时在同一事务内写入
     */
    public ProblemVersion publishVersion(ProblemVersion version, List<TestCase> cases,
                                         Approval approval) {
        if (version.caseCount() != cases.size()) {
            throw new IllegalArgumentException(
                    "caseCount 与用例数量不一致：" + version.caseCount() + " != " + cases.size());
        }
        Instant now = Instant.now();
        Instant createdAt = version.createdAt() == null ? now : version.createdAt();
        VersionStatus status = version.status() == null ? VersionStatus.PUBLISHED : version.status();
        return Jdbc.inTransaction(provider, connection -> {
            long versionId = Jdbc.insert(connection,
                    "INSERT INTO problem_version (problem_id, version_no, data_source, status,"
                            + " generator_source, reference_solution_source, checker_source,"
                            + " generator_file_name, generator_size_bytes, generator_sha256,"
                            + " reference_file_name, reference_size_bytes, reference_sha256,"
                            + " checker_file_name, checker_size_bytes, checker_sha256,"
                            + " time_limit_ms, memory_limit_mb, case_count, random_seed, data_hash,"
                            + " checker_checked_at, checker_check_passed, health_checked_at,"
                            + " health_check_passed, frozen_at, created_by, created_at,"
                            + " confirmed_by, confirmed_at)"
                            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?,"
                            + " ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    statement -> bindVersion(statement, version, createdAt, status));
            insertCases(connection, versionId, cases);
            int updated = Jdbc.update(connection,
                    "UPDATE problem SET current_version_id = ?, status = 'PUBLISHED',"
                            + " updated_at = ? WHERE id = ?",
                    statement -> {
                        statement.setLong(1, versionId);
                        Jdbc.setInstant(statement, 2, now);
                        statement.setLong(3, version.problemId());
                    });
            if (updated != 1) {
                throw new SQLException("题目不存在，版本发布失败：" + version.problemId());
            }
            if (approval != null) {
                insertApproval(connection, approval);
            }
            return new ProblemVersion(versionId, version.problemId(), version.versionNo(),
                    version.dataSource(), version.generatorSource(),
                    version.referenceSolutionSource(), version.checkerSource(),
                    version.generatorScript(), version.referenceScript(),
                    version.checkerScript(), version.timeLimitMs(), version.memoryLimitMb(),
                    version.caseCount(), version.randomSeed(), version.dataHash(), status,
                    version.checkerCheckPassed(), version.checkerCheckedAt(),
                    version.healthCheckPassed(), version.healthCheckedAt(), version.frozenAt(),
                    version.createdBy(), createdAt, version.confirmedBy(),
                    version.confirmedAt());
        });
    }

    public Optional<Problem> findById(long id) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + PROBLEM_COLUMNS + " FROM problem WHERE id = ?")) {
                statement.setLong(1, id);
                try (ResultSet resultSet = statement.executeQuery()) {
                    return resultSet.next() ? Optional.of(mapProblem(resultSet)) : Optional.empty();
                }
            }
        });
    }

    public List<Problem> findAll() {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + PROBLEM_COLUMNS + " FROM problem ORDER BY id");
                 ResultSet resultSet = statement.executeQuery()) {
                List<Problem> problems = new ArrayList<>();
                while (resultSet.next()) {
                    problems.add(mapProblem(resultSet));
                }
                return problems;
            }
        });
    }

    public List<Problem> findByCreator(long creatorId) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + PROBLEM_COLUMNS + " FROM problem WHERE created_by = ? ORDER BY id")) {
                statement.setLong(1, creatorId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    List<Problem> problems = new ArrayList<>();
                    while (resultSet.next()) {
                        problems.add(mapProblem(resultSet));
                    }
                    return problems;
                }
            }
        });
    }

    public Optional<ProblemVersion> findVersionById(long id) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + VERSION_COLUMNS + " FROM problem_version WHERE id = ?")) {
                statement.setLong(1, id);
                try (ResultSet resultSet = statement.executeQuery()) {
                    return resultSet.next()
                            ? Optional.of(mapVersion(resultSet)) : Optional.empty();
                }
            }
        });
    }

    /** 查找属于指定教师题目的版本；用于教师隔离。 */
    public Optional<ProblemVersion> findVersionOwnedBy(long versionId, long teacherId) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT v." + VERSION_COLUMNS.replace(", ", ", v.")
                            + " FROM problem_version v JOIN problem p ON p.id = v.problem_id"
                            + " WHERE v.id = ? AND p.created_by = ?")) {
                statement.setLong(1, versionId);
                statement.setLong(2, teacherId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    return resultSet.next()
                            ? Optional.of(mapVersion(resultSet)) : Optional.empty();
                }
            }
        });
    }

    public Optional<ProblemVersion> findVersionByProblemAndNo(long problemId, int versionNo) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + VERSION_COLUMNS
                            + " FROM problem_version WHERE problem_id = ? AND version_no = ?")) {
                statement.setLong(1, problemId);
                statement.setInt(2, versionNo);
                try (ResultSet resultSet = statement.executeQuery()) {
                    return resultSet.next()
                            ? Optional.of(mapVersion(resultSet)) : Optional.empty();
                }
            }
        });
    }

    public List<ProblemVersion> listVersionsByProblem(long problemId) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + VERSION_COLUMNS
                            + " FROM problem_version WHERE problem_id = ? ORDER BY version_no")) {
                statement.setLong(1, problemId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    List<ProblemVersion> versions = new ArrayList<>();
                    while (resultSet.next()) {
                        versions.add(mapVersion(resultSet));
                    }
                    return versions;
                }
            }
        });
    }

    public List<TestCase> listTestCases(long versionId) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + CASE_COLUMNS
                            + " FROM test_case WHERE version_id = ? ORDER BY case_no")) {
                statement.setLong(1, versionId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    List<TestCase> cases = new ArrayList<>();
                    while (resultSet.next()) {
                        cases.add(mapCase(resultSet));
                    }
                    return cases;
                }
            }
        });
    }

    public int countTestCases(long versionId) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT COUNT(*) FROM test_case WHERE version_id = ?")) {
                statement.setLong(1, versionId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    resultSet.next();
                    return resultSet.getInt(1);
                }
            }
        });
    }

    public boolean markVersionConfirmed(long versionId, long confirmedBy, Instant confirmedAt) {
        return Jdbc.withConnection(provider, connection -> Jdbc.update(connection,
                "UPDATE problem_version SET confirmed_by = ?, confirmed_at = ? WHERE id = ?",
                statement -> {
                    statement.setLong(1, confirmedBy);
                    Jdbc.setInstant(statement, 2, confirmedAt);
                    statement.setLong(3, versionId);
                }) == 1);
    }

    private static void bindVersion(PreparedStatement statement, ProblemVersion version,
                                    Instant createdAt, VersionStatus status) throws SQLException {
        statement.setLong(1, version.problemId());
        statement.setInt(2, version.versionNo());
        statement.setString(3, version.dataSource().name());
        statement.setString(4, status.name());
        statement.setString(5, version.generatorSource());
        statement.setString(6, version.referenceSolutionSource());
        statement.setString(7, version.checkerSource());
        setScript(statement, 8, version.generatorScript());
        setScript(statement, 11, version.referenceScript());
        setScript(statement, 14, version.checkerScript());
        statement.setInt(17, version.timeLimitMs());
        statement.setInt(18, version.memoryLimitMb());
        statement.setInt(19, version.caseCount());
        statement.setObject(20, version.randomSeed(), Types.BIGINT);
        statement.setString(21, version.dataHash());
        Jdbc.setInstant(statement, 22, version.checkerCheckedAt());
        statement.setBoolean(23, version.checkerCheckPassed());
        Jdbc.setInstant(statement, 24, version.healthCheckedAt());
        statement.setBoolean(25, version.healthCheckPassed());
        Jdbc.setInstant(statement, 26, version.frozenAt());
        statement.setLong(27, version.createdBy());
        Jdbc.setInstant(statement, 28, createdAt);
        statement.setObject(29, version.confirmedBy(), Types.BIGINT);
        Jdbc.setInstant(statement, 30, version.confirmedAt());
    }

    private static void setScript(PreparedStatement statement, int startIndex, ScriptInfo info)
            throws SQLException {
        if (info == null) {
            statement.setString(startIndex, null);
            statement.setObject(startIndex + 1, null, Types.INTEGER);
            statement.setString(startIndex + 2, null);
            return;
        }
        statement.setString(startIndex, info.fileName());
        statement.setObject(startIndex + 1, info.sizeBytes(), Types.INTEGER);
        statement.setString(startIndex + 2, info.sha256());
    }

    private static void insertCases(java.sql.Connection connection, long versionId,
                                    List<TestCase> cases) throws SQLException {
        if (cases.isEmpty()) {
            return;
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO test_case (version_id, case_no, input_text, expected_output, source,"
                        + " input_hash, expected_hash) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            for (TestCase testCase : cases) {
                statement.setLong(1, versionId);
                statement.setInt(2, testCase.caseNo());
                statement.setString(3, testCase.inputText());
                statement.setString(4, testCase.expectedOutput());
                statement.setString(5, testCase.source().name());
                statement.setString(6, testCase.inputHash());
                statement.setString(7, testCase.expectedHash());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private static void insertApproval(java.sql.Connection connection, Approval approval)
            throws SQLException {
        Jdbc.insert(connection,
                "INSERT INTO approval (action, object_type, object_id, object_version, operator_id,"
                        + " operated_at, conclusion, comment) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                statement -> {
                    statement.setString(1, approval.action().name());
                    statement.setString(2, approval.objectType());
                    statement.setLong(3, approval.objectId());
                    statement.setObject(4, approval.objectVersion(), Types.INTEGER);
                    statement.setLong(5, approval.operatorId());
                    Jdbc.setInstant(statement, 6, approval.operatedAt());
                    statement.setString(7, approval.conclusion());
                    statement.setString(8, approval.comment());
                });
    }

    private static Problem mapProblem(ResultSet resultSet) throws SQLException {
        long currentVersion = resultSet.getLong("current_version_id");
        Long currentVersionId = resultSet.wasNull() ? null : currentVersion;
        return new Problem(
                resultSet.getLong("id"),
                resultSet.getString("title"),
                resultSet.getString("statement_md"),
                resultSet.getString("input_spec"),
                resultSet.getString("output_spec"),
                resultSet.getString("sample_md"),
                resultSet.getString("knowledge_points"),
                resultSet.getString("difficulty"),
                ProblemStatus.valueOf(resultSet.getString("status")),
                currentVersionId,
                resultSet.getLong("created_by"),
                Jdbc.getInstant(resultSet, "created_at"),
                Jdbc.getInstant(resultSet, "updated_at"));
    }

    private static ProblemVersion mapVersion(ResultSet resultSet) throws SQLException {
        long seed = resultSet.getLong("random_seed");
        Long randomSeed = resultSet.wasNull() ? null : seed;
        long confirmedByRaw = resultSet.getLong("confirmed_by");
        Long confirmedBy = resultSet.wasNull() ? null : confirmedByRaw;
        return new ProblemVersion(
                resultSet.getLong("id"),
                resultSet.getLong("problem_id"),
                resultSet.getInt("version_no"),
                DataSourceType.valueOf(resultSet.getString("data_source")),
                resultSet.getString("generator_source"),
                resultSet.getString("reference_solution_source"),
                resultSet.getString("checker_source"),
                readScript(resultSet, "generator"),
                readScript(resultSet, "reference"),
                readScript(resultSet, "checker"),
                resultSet.getInt("time_limit_ms"),
                resultSet.getInt("memory_limit_mb"),
                resultSet.getInt("case_count"),
                randomSeed,
                resultSet.getString("data_hash"),
                VersionStatus.valueOf(resultSet.getString("status")),
                resultSet.getBoolean("checker_check_passed"),
                Jdbc.getInstant(resultSet, "checker_checked_at"),
                resultSet.getBoolean("health_check_passed"),
                Jdbc.getInstant(resultSet, "health_checked_at"),
                Jdbc.getInstant(resultSet, "frozen_at"),
                resultSet.getLong("created_by"),
                Jdbc.getInstant(resultSet, "created_at"),
                confirmedBy,
                Jdbc.getInstant(resultSet, "confirmed_at"));
    }

    private static ScriptInfo readScript(ResultSet resultSet, String prefix) throws SQLException {
        String fileName = resultSet.getString(prefix + "_file_name");
        if (fileName == null) {
            return null;
        }
        int size = resultSet.getInt(prefix + "_size_bytes");
        Integer sizeBytes = resultSet.wasNull() ? null : size;
        return new ScriptInfo(fileName, sizeBytes, resultSet.getString(prefix + "_sha256"));
    }

    private static TestCase mapCase(ResultSet resultSet) throws SQLException {
        return new TestCase(
                resultSet.getLong("id"),
                resultSet.getLong("version_id"),
                resultSet.getInt("case_no"),
                resultSet.getString("input_text"),
                resultSet.getString("expected_output"),
                DataSourceType.valueOf(resultSet.getString("source")),
                resultSet.getString("input_hash"),
                resultSet.getString("expected_hash"));
    }
}
