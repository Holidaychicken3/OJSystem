package com.ojsystem.server.dao;

import com.ojsystem.common.api.StudentSubmissionView;
import com.ojsystem.common.api.TeacherSubmissionView;
import com.ojsystem.common.model.CaseResult;
import com.ojsystem.common.model.CaseResultStatus;
import com.ojsystem.common.model.JudgeRecord;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Submission;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.Jdbc;
import com.ojsystem.server.teacher.AnalysisRow;
import com.ojsystem.server.teacher.TalkQueueAggregate;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * 提交、判题记录与逐用例结果访问。
 *
 * <p>事务边界：{@link #saveJudgeResult} 在同一事务内完成“插入判题记录 + 批量插入用例结果 +
 * 更新提交状态”，保证不会出现“状态已变但用例结果缺失”的中间态。</p>
 */
public final class SubmissionDao {

    private static final String SUBMISSION_COLUMNS =
            "id, student_id, problem_id, version_id, code, code_hash, language, status,"
                    + " created_at, updated_at";

    private static final String RECORD_COLUMNS =
            "id, submission_id, version_id, overall_status, total_cases, passed_cases, elapsed_ms,"
                    + " heap_peak_mb, rss_peak_mb, error_code, started_at, finished_at";

    private static final String CASE_RESULT_COLUMNS =
            "id, judge_record_id, case_no, status, elapsed_ms, heap_peak_mb, rss_peak_mb, reason_code";

    private final ConnectionProvider provider;

    public SubmissionDao(ConnectionProvider provider) {
        this.provider = provider;
    }

    public Submission insert(Submission submission) {
        Instant now = Instant.now();
        Instant createdAt = submission.createdAt() == null ? now : submission.createdAt();
        Instant updatedAt = submission.updatedAt() == null ? createdAt : submission.updatedAt();
        JudgeStatus status = submission.status() == null ? JudgeStatus.CREATED : submission.status();
        return Jdbc.withConnection(provider, connection -> {
            long id = Jdbc.insert(connection,
                    "INSERT INTO submission (student_id, problem_id, version_id, code, code_hash,"
                            + " language, status, created_at, updated_at)"
                            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    statement -> {
                        statement.setLong(1, submission.studentId());
                        statement.setLong(2, submission.problemId());
                        statement.setLong(3, submission.versionId());
                        statement.setString(4, submission.code());
                        statement.setString(5, submission.codeHash());
                        statement.setString(6, submission.language());
                        statement.setString(7, status.name());
                        Jdbc.setInstant(statement, 8, createdAt);
                        Jdbc.setInstant(statement, 9, updatedAt);
                    });
            return new Submission(id, submission.studentId(), submission.problemId(),
                    submission.versionId(), submission.code(), submission.codeHash(),
                    submission.language(), status, createdAt, updatedAt);
        });
    }

    public Optional<Submission> findById(long id) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + SUBMISSION_COLUMNS + " FROM submission WHERE id = ?")) {
                statement.setLong(1, id);
                try (ResultSet resultSet = statement.executeQuery()) {
                    return resultSet.next()
                            ? Optional.of(mapSubmission(resultSet)) : Optional.empty();
                }
            }
        });
    }

    /** 按学生分页查询，最近提交在前。 */
    public List<Submission> findByStudent(long studentId, int limit, int offset) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + SUBMISSION_COLUMNS
                            + " FROM submission WHERE student_id = ?"
                            + " ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?")) {
                statement.setLong(1, studentId);
                statement.setInt(2, limit);
                statement.setInt(3, offset);
                return readSubmissions(statement);
            }
        });
    }

    /** 教师 AI 总结候选：指定版本下处于给定状态的提交，按提交编号升序。 */
    public List<Submission> findForAnalysis(long problemId, long versionId,
                                            List<JudgeStatus> statuses, int limit) {
        if (statuses == null || statuses.isEmpty() || limit <= 0) {
            return List.of();
        }
        return Jdbc.withConnection(provider, connection -> {
            StringBuilder sql = new StringBuilder("SELECT ").append(SUBMISSION_COLUMNS)
                    .append(" FROM submission WHERE problem_id = ? AND version_id = ? AND status IN (");
            for (int i = 0; i < statuses.size(); i++) {
                sql.append(i == 0 ? "?" : ", ?");
            }
            sql.append(") ORDER BY id LIMIT ?");
            try (PreparedStatement statement = connection.prepareStatement(sql.toString())) {
                int index = 1;
                statement.setLong(index++, problemId);
                statement.setLong(index++, versionId);
                for (JudgeStatus status : statuses) {
                    statement.setString(index++, status.name());
                }
                statement.setInt(index, limit);
                return readSubmissions(statement);
            }
        });
    }

    /** 按题目查询，支撑教师查看提交记录与教学统计。 */
    public List<Submission> findByProblem(long problemId) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + SUBMISSION_COLUMNS
                            + " FROM submission WHERE problem_id = ? ORDER BY created_at, id")) {
                statement.setLong(1, problemId);
                return readSubmissions(statement);
            }
        });
    }

    public Optional<Submission> findLatestByStudentAndProblem(long studentId, long problemId) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + SUBMISSION_COLUMNS
                            + " FROM submission WHERE student_id = ? AND problem_id = ?"
                            + " ORDER BY created_at DESC, id DESC LIMIT 1")) {
                statement.setLong(1, studentId);
                statement.setLong(2, problemId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    return resultSet.next()
                            ? Optional.of(mapSubmission(resultSet)) : Optional.empty();
                }
            }
        });
    }

    /**
     * 重复提交判定（Q-12）：同一学生、同一题目、代码哈希相同，且创建时间不早于 since。
     */
    public boolean existsDuplicate(long studentId, long problemId, String codeHash, Instant since) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT 1 FROM submission WHERE student_id = ? AND problem_id = ?"
                            + " AND code_hash = ? AND created_at >= ? LIMIT 1")) {
                statement.setLong(1, studentId);
                statement.setLong(2, problemId);
                statement.setString(3, codeHash);
                Jdbc.setInstant(statement, 4, since);
                try (ResultSet resultSet = statement.executeQuery()) {
                    return resultSet.next();
                }
            }
        });
    }

    public boolean updateStatus(long id, JudgeStatus status, Instant updatedAt) {
        Instant at = updatedAt == null ? Instant.now() : updatedAt;
        return Jdbc.inTransaction(provider, connection -> {
            int updated = Jdbc.update(connection,
                    "UPDATE submission SET status = ?, updated_at = ? WHERE id = ?",
                    statement -> {
                        statement.setString(1, status.name());
                        Jdbc.setInstant(statement, 2, at);
                        statement.setLong(3, id);
                    });
            if (updated == 1) {
                appendStatusEvent(connection, id, status, at);
            }
            return updated == 1;
        });
    }

    /** 按状态查询，用于判题恢复与队列重放（FR-O-03）。 */
    public List<Submission> findByStatus(JudgeStatus status) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + SUBMISSION_COLUMNS
                            + " FROM submission WHERE status = ? ORDER BY created_at, id")) {
                statement.setString(1, status.name());
                return readSubmissions(statement);
            }
        });
    }

    /**
     * 原子领取队首提交：按入队时间（updated_at）FIFO，使用“读取候选 + 条件更新”的乐观领取。
     *
     * <p>并发 worker 可能同时读到同一条候选，只有条件更新成功者获得该提交，失败者重试下一条；
     * 因此同一提交只会被一个判题线程领取（FR-J-01.3、FR-J-01.4、FR-J-08.3）。</p>
     */
    public Optional<Submission> claimNextQueued(Instant now) {
        Instant claimedAt = now == null ? Instant.now() : now;
        for (int attempt = 0; attempt < 5; attempt++) {
            Optional<Submission> candidate = findOldestQueued();
            if (candidate.isEmpty()) {
                return Optional.empty();
            }
            Submission row = candidate.get();
            boolean claimed = updateStatusIfCurrent(row.id(), JudgeStatus.QUEUED,
                    JudgeStatus.COMPILING, claimedAt);
            if (claimed) {
                return Optional.of(new Submission(row.id(), row.studentId(), row.problemId(),
                        row.versionId(), row.code(), row.codeHash(), row.language(),
                        JudgeStatus.COMPILING, row.createdAt(), claimedAt));
            }
        }
        return Optional.empty();
    }

    private Optional<Submission> findOldestQueued() {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + SUBMISSION_COLUMNS
                            + " FROM submission WHERE status = ?"
                            + " ORDER BY updated_at, id LIMIT 1")) {
                statement.setString(1, JudgeStatus.QUEUED.name());
                try (ResultSet resultSet = statement.executeQuery()) {
                    return resultSet.next()
                            ? Optional.of(mapSubmission(resultSet)) : Optional.empty();
                }
            }
        });
    }

    /** 条件更新状态：只有当前状态等于 expected 时才写，返回是否成功。 */
    public boolean updateStatusIfCurrent(long id, JudgeStatus expected, JudgeStatus next,
                                         Instant updatedAt) {
        Instant at = updatedAt == null ? Instant.now() : updatedAt;
        return Jdbc.inTransaction(provider, connection -> {
            int updated = Jdbc.update(connection,
                    "UPDATE submission SET status = ?, updated_at = ? WHERE id = ? AND status = ?",
                    statement -> {
                        statement.setString(1, next.name());
                        Jdbc.setInstant(statement, 2, at);
                        statement.setLong(3, id);
                        statement.setString(4, expected.name());
                    });
            if (updated == 1) {
                appendStatusEvent(connection, id, next, at);
            }
            return updated == 1;
        });
    }

    /** 服务/worker 重启时把未完成状态放回队列（FR-J-01.6、FR-O-03）。 */
    public int resetInFlightToQueued(Instant now) {
        return Jdbc.withConnection(provider, connection -> Jdbc.update(connection,
                "UPDATE submission SET status = ?, updated_at = ?"
                        + " WHERE status IN (?, ?, ?, ?)",
                statement -> {
                    statement.setString(1, JudgeStatus.QUEUED.name());
                    Jdbc.setInstant(statement, 2, now == null ? Instant.now() : now);
                    statement.setString(3, JudgeStatus.CREATED.name());
                    statement.setString(4, JudgeStatus.COMPILING.name());
                    statement.setString(5, JudgeStatus.RUNNING.name());
                    statement.setString(6, JudgeStatus.JUDGING.name());
                }));
    }

    /** 该提交已产生的判题记录数，用于限制系统错误重试次数。 */
    public long countJudgeRecords(long submissionId) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT COUNT(*) FROM judge_record WHERE submission_id = ?")) {
                statement.setLong(1, submissionId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    resultSet.next();
                    return resultSet.getLong(1);
                }
            }
        });
    }

    /** 查找 since 之后同学生、同题目、同代码哈希的提交（Q-12 重复提交判定）。 */
    public Optional<Submission> findRecentDuplicate(long studentId, long problemId,
                                                    String codeHash, Instant since) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + SUBMISSION_COLUMNS
                            + " FROM submission WHERE student_id = ? AND problem_id = ?"
                            + " AND code_hash = ? AND created_at >= ?"
                            + " ORDER BY created_at DESC, id DESC LIMIT 1")) {
                statement.setLong(1, studentId);
                statement.setLong(2, problemId);
                statement.setString(3, codeHash);
                Jdbc.setInstant(statement, 4, since);
                try (ResultSet resultSet = statement.executeQuery()) {
                    return resultSet.next()
                            ? Optional.of(mapSubmission(resultSet)) : Optional.empty();
                }
            }
        });
    }

    /**
     * 保存一次判题结果：插入判题记录、批量插入逐用例结果、更新提交状态。
     *
     * @param record           判题记录；id 由本方法回填
     * @param results          逐用例结果；judgeRecordId 可为 0，由本方法回填
     * @param submissionStatus 提交的最终状态
     */
    public JudgeRecord saveJudgeResult(JudgeRecord record, List<CaseResult> results,
                                       JudgeStatus submissionStatus) {
        Instant finishedAt = record.finishedAt() == null ? Instant.now() : record.finishedAt();
        return Jdbc.inTransaction(provider, connection -> {
            long recordId = Jdbc.insert(connection,
                    "INSERT INTO judge_record (submission_id, version_id, overall_status,"
                            + " total_cases, passed_cases, elapsed_ms, heap_peak_mb, rss_peak_mb,"
                            + " error_code, started_at, finished_at)"
                            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    statement -> {
                        statement.setLong(1, record.submissionId());
                        statement.setLong(2, record.versionId());
                        statement.setString(3, record.overallStatus().name());
                        statement.setInt(4, record.totalCases());
                        statement.setInt(5, record.passedCases());
                        statement.setLong(6, record.elapsedMs());
                        statement.setObject(7, record.heapPeakMb(), Types.INTEGER);
                        statement.setObject(8, record.rssPeakMb(), Types.INTEGER);
                        statement.setString(9, record.errorCode());
                        Jdbc.setInstant(statement, 10, record.startedAt());
                        Jdbc.setInstant(statement, 11, finishedAt);
                    });
            insertCaseResults(connection, recordId, results);
            int updated = Jdbc.update(connection,
                    "UPDATE submission SET status = ?, updated_at = ? WHERE id = ?",
                    statement -> {
                        statement.setString(1, submissionStatus.name());
                        Jdbc.setInstant(statement, 2, finishedAt);
                        statement.setLong(3, record.submissionId());
                    });
            if (updated != 1) {
                throw new SQLException("提交不存在，判题结果保存失败：" + record.submissionId());
            }
            appendStatusEvent(connection, record.submissionId(), submissionStatus, finishedAt);
            return new JudgeRecord(recordId, record.submissionId(), record.versionId(),
                    record.overallStatus(), record.totalCases(), record.passedCases(),
                    record.elapsedMs(), record.heapPeakMb(), record.rssPeakMb(),
                    record.errorCode(), record.startedAt(), finishedAt);
        });
    }

    public List<JudgeRecord> findJudgeRecords(long submissionId) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + RECORD_COLUMNS
                            + " FROM judge_record WHERE submission_id = ? ORDER BY id")) {
                statement.setLong(1, submissionId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    List<JudgeRecord> records = new ArrayList<>();
                    while (resultSet.next()) {
                        records.add(mapRecord(resultSet));
                    }
                    return records;
                }
            }
        });
    }

    public Optional<JudgeRecord> findLatestJudgeRecord(long submissionId) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + RECORD_COLUMNS
                            + " FROM judge_record WHERE submission_id = ?"
                            + " ORDER BY id DESC LIMIT 1")) {
                statement.setLong(1, submissionId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    return resultSet.next()
                            ? Optional.of(mapRecord(resultSet)) : Optional.empty();
                }
            }
        });
    }

    public List<CaseResult> findCaseResults(long judgeRecordId) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + CASE_RESULT_COLUMNS
                            + " FROM case_result WHERE judge_record_id = ? ORDER BY case_no")) {
                statement.setLong(1, judgeRecordId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    List<CaseResult> results = new ArrayList<>();
                    while (resultSet.next()) {
                        results.add(mapCaseResult(resultSet));
                    }
                    return results;
                }
            }
        });
    }

    private static void insertCaseResults(java.sql.Connection connection, long recordId,
                                          List<CaseResult> results) throws SQLException {
        if (results.isEmpty()) {
            return;
        }
        try (PreparedStatement statement = connection.prepareStatement(
                "INSERT INTO case_result (judge_record_id, case_no, status, elapsed_ms,"
                        + " heap_peak_mb, rss_peak_mb, reason_code) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            for (CaseResult result : results) {
                statement.setLong(1, recordId);
                statement.setInt(2, result.caseNo());
                statement.setString(3, result.status().name());
                statement.setLong(4, result.elapsedMs());
                statement.setObject(5, result.heapPeakMb(), Types.INTEGER);
                statement.setObject(6, result.rssPeakMb(), Types.INTEGER);
                statement.setString(7, result.reasonCode());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    /** 教师提交记录分页查询；数据范围限定为本人创建的题目（S5-D4）。 */
    public List<TeacherSubmissionView> listForTeacher(long teacherId, Long problemId,
                                                      String studentAccount, JudgeStatus status,
                                                      int limit, int offset) {
        return Jdbc.withConnection(provider, connection -> {
            StringBuilder sql = new StringBuilder(TEACHER_SUBMISSION_SELECT);
            List<Object> params = new ArrayList<>();
            appendTeacherFilters(sql, params, teacherId, problemId, studentAccount, status);
            sql.append(" ORDER BY s.created_at DESC, s.id DESC LIMIT ? OFFSET ?");
            try (PreparedStatement statement = connection.prepareStatement(sql.toString())) {
                int index = bind(statement, params, 1);
                statement.setInt(index++, limit);
                statement.setInt(index, offset);
                try (ResultSet resultSet = statement.executeQuery()) {
                    List<TeacherSubmissionView> views = new ArrayList<>();
                    while (resultSet.next()) {
                        views.add(mapTeacherSubmission(resultSet));
                    }
                    return views;
                }
            }
        });
    }

    public long countForTeacher(long teacherId, Long problemId, String studentAccount,
                                JudgeStatus status) {
        return Jdbc.withConnection(provider, connection -> {
            StringBuilder sql = new StringBuilder(
                    "SELECT COUNT(*) FROM submission s"
                            + " JOIN problem p ON p.id = s.problem_id AND p.created_by = ?"
                            + " JOIN app_user u ON u.id = s.student_id WHERE 1 = 1");
            List<Object> params = new ArrayList<>();
            appendTeacherFilters(sql, params, teacherId, problemId, studentAccount, status);
            try (PreparedStatement statement = connection.prepareStatement(sql.toString())) {
                bind(statement, params, 1);
                try (ResultSet resultSet = statement.executeQuery()) {
                    resultSet.next();
                    return resultSet.getLong(1);
                }
            }
        });
    }

    /** 教师查看单条提交；非本人题目返回空。 */
    public Optional<TeacherSubmissionView> findForTeacher(long teacherId, long submissionId) {
        return Jdbc.withConnection(provider, connection -> {
            String sql = TEACHER_SUBMISSION_SELECT + " AND s.id = ?";
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setLong(1, teacherId);
                statement.setLong(2, submissionId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    return resultSet.next()
                            ? Optional.of(mapTeacherSubmission(resultSet)) : Optional.empty();
                }
            }
        });
    }

    /** 讲题队列聚合：只统计本人题目的已发布版本。 */
    public List<TalkQueueAggregate> aggregateTalkQueue(long teacherId) {
        return Jdbc.withConnection(provider, connection -> {
            String sql = "SELECT p.id, p.title, p.current_version_id,"
                    + " COUNT(DISTINCT s.student_id) AS submitted_students,"
                    + " COUNT(DISTINCT CASE WHEN s.status IN"
                    + " ('WRONG_ANSWER','TIME_LIMIT_EXCEEDED','MEMORY_LIMIT_EXCEEDED')"
                    + " THEN s.student_id END) AS failed_students"
                    + " FROM problem p JOIN submission s ON s.problem_id = p.id"
                    + " WHERE p.created_by = ? AND p.current_version_id IS NOT NULL"
                    + " GROUP BY p.id, p.title, p.current_version_id";
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setLong(1, teacherId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    List<TalkQueueAggregate> rows = new ArrayList<>();
                    while (resultSet.next()) {
                        long version = resultSet.getLong("current_version_id");
                        Long currentVersionId = resultSet.wasNull() ? null : version;
                        rows.add(new TalkQueueAggregate(resultSet.getLong("id"),
                                resultSet.getString("title"), currentVersionId,
                                resultSet.getInt("submitted_students"),
                                resultSet.getInt("failed_students")));
                    }
                    return rows;
                }
            }
        });
    }

    /** 教学分析（FR-L-04）：本人题目下已结束提交 + 最新判题记录与原因码。 */
    public List<AnalysisRow> listAnalysisRows(long teacherId, Long problemId) {
        return Jdbc.withConnection(provider, connection -> {
            StringBuilder sql = new StringBuilder(ANALYSIS_ROW_SELECT)
                    .append(" WHERE p.created_by = ?");
            if (problemId != null) {
                sql.append(" AND s.problem_id = ?");
            }
            sql.append(" ORDER BY s.id");
            try (PreparedStatement statement = connection.prepareStatement(sql.toString())) {
                statement.setLong(1, teacherId);
                if (problemId != null) {
                    statement.setLong(2, problemId);
                }
                return readAnalysisRows(statement);
            }
        });
    }

    /** 学生自查清单（FR-L-02）：本人所有已结束提交 + 最新判题记录与原因码。 */
    public List<AnalysisRow> listChecklistRows(long studentId) {
        return Jdbc.withConnection(provider, connection -> {
            String sql = ANALYSIS_ROW_SELECT
                    + " WHERE s.student_id = ? AND s.status IN " + TERMINAL_STATUSES
                    + " ORDER BY s.id";
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setLong(1, studentId);
                return readAnalysisRows(statement);
            }
        });
    }

    /** 学生本人提交历史，固定倒序分页（FR-S-08）。 */
    public List<StudentSubmissionView> listHistory(long studentId, Long problemId,
                                                   int limit, int offset) {
        return Jdbc.withConnection(provider, connection -> {
            StringBuilder sql = new StringBuilder(STUDENT_SUBMISSION_SELECT);
            List<Object> params = new ArrayList<>();
            appendStudentFilters(sql, params, studentId, problemId);
            sql.append(" ORDER BY s.created_at DESC, s.id DESC LIMIT ? OFFSET ?");
            try (PreparedStatement statement = connection.prepareStatement(sql.toString())) {
                int index = bind(statement, params, 1);
                statement.setInt(index++, limit);
                statement.setInt(index, offset);
                try (ResultSet resultSet = statement.executeQuery()) {
                    List<StudentSubmissionView> views = new ArrayList<>();
                    while (resultSet.next()) {
                        views.add(mapStudentSubmission(resultSet));
                    }
                    return views;
                }
            }
        });
    }

    public long countByStudent(long studentId, Long problemId) {
        return Jdbc.withConnection(provider, connection -> {
            StringBuilder sql = new StringBuilder(
                    "SELECT COUNT(*) FROM submission s WHERE 1 = 1");
            List<Object> params = new ArrayList<>();
            appendStudentFilters(sql, params, studentId, problemId);
            try (PreparedStatement statement = connection.prepareStatement(sql.toString())) {
                bind(statement, params, 1);
                try (ResultSet resultSet = statement.executeQuery()) {
                    resultSet.next();
                    return resultSet.getLong(1);
                }
            }
        });
    }

    /** 判题状态出站事件行。 */
    public record StatusEventRow(long id, long submissionId, long studentId, long problemId,
                                 String status, long createdAtMillis) {
    }

    /** 读取游标之后的事件，按 id 升序，供 API 进程投递 SSE。 */
    public List<StatusEventRow> readStatusEventsAfter(long cursor, int limit) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT e.id, e.submission_id, e.status, e.created_at,"
                            + " s.student_id, s.problem_id"
                            + " FROM submission_status_event e"
                            + " JOIN submission s ON s.id = e.submission_id"
                            + " WHERE e.id > ? ORDER BY e.id LIMIT ?")) {
                statement.setLong(1, cursor);
                statement.setInt(2, limit);
                try (ResultSet resultSet = statement.executeQuery()) {
                    List<StatusEventRow> rows = new ArrayList<>();
                    while (resultSet.next()) {
                        rows.add(new StatusEventRow(
                                resultSet.getLong("id"),
                                resultSet.getLong("submission_id"),
                                resultSet.getLong("student_id"),
                                resultSet.getLong("problem_id"),
                                resultSet.getString("status"),
                                Jdbc.getInstant(resultSet, "created_at").toEpochMilli()));
                    }
                    return rows;
                }
            }
        });
    }

    /** 当前最大事件序号，用于投递器启动时避免重放历史。 */
    public long maxStatusEventId() {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT COALESCE(MAX(id), 0) FROM submission_status_event");
                 ResultSet resultSet = statement.executeQuery()) {
                resultSet.next();
                return resultSet.getLong(1);
            }
        });
    }

    private static void appendStatusEvent(java.sql.Connection connection, long submissionId,
                                          JudgeStatus status, Instant at) throws SQLException {
        Jdbc.insert(connection,
                "INSERT INTO submission_status_event (submission_id, status, created_at)"
                        + " VALUES (?, ?, ?)",
                statement -> {
                    statement.setLong(1, submissionId);
                    statement.setString(2, status.name());
                    Jdbc.setInstant(statement, 3, at);
                });
    }

    private static final String TERMINAL_STATUSES =
            "('ACCEPTED','WRONG_ANSWER','TIME_LIMIT_EXCEEDED','MEMORY_LIMIT_EXCEEDED',"
                    + "'RUNTIME_ERROR','COMPILE_ERROR','SYSTEM_ERROR')";

    private static final String ANALYSIS_ROW_SELECT =
            "SELECT s.id AS submission_id, s.student_id, s.problem_id, p.title AS problem_title,"
                    + " p.knowledge_points, u.class_name, s.status, s.created_at,"
                    + " r.passed_cases, r.total_cases, r.elapsed_ms,"
                    + " (SELECT GROUP_CONCAT(DISTINCT cr.reason_code ORDER BY cr.reason_code)"
                    + " FROM case_result cr WHERE cr.judge_record_id = r.id) AS reason_codes"
                    + " FROM submission s"
                    + " JOIN problem p ON p.id = s.problem_id"
                    + " JOIN app_user u ON u.id = s.student_id"
                    + " LEFT JOIN judge_record r ON r.id ="
                    + " (SELECT MAX(r2.id) FROM judge_record r2 WHERE r2.submission_id = s.id)";

    private static List<AnalysisRow> readAnalysisRows(PreparedStatement statement)
            throws SQLException {
        try (ResultSet resultSet = statement.executeQuery()) {
            List<AnalysisRow> rows = new ArrayList<>();
            while (resultSet.next()) {
                rows.add(new AnalysisRow(
                        resultSet.getLong("submission_id"),
                        resultSet.getLong("student_id"),
                        resultSet.getLong("problem_id"),
                        resultSet.getString("problem_title"),
                        resultSet.getString("knowledge_points"),
                        resultSet.getString("class_name"),
                        resultSet.getString("status"),
                        Jdbc.getInstant(resultSet, "created_at"),
                        nullableInt(resultSet, "passed_cases"),
                        nullableInt(resultSet, "total_cases"),
                        nullableLong(resultSet, "elapsed_ms"),
                        resultSet.getString("reason_codes")));
            }
            return rows;
        }
    }

    private static final String STUDENT_SUBMISSION_SELECT =
            "SELECT s.id, s.problem_id, p.title, s.status, s.created_at,"
                    + " r.elapsed_ms, r.heap_peak_mb, r.rss_peak_mb, r.total_cases, r.passed_cases"
                    + " FROM submission s"
                    + " JOIN problem p ON p.id = s.problem_id"
                    + " LEFT JOIN judge_record r ON r.id ="
                    + " (SELECT MAX(r2.id) FROM judge_record r2 WHERE r2.submission_id = s.id)"
                    + " WHERE 1 = 1";

    private static void appendStudentFilters(StringBuilder sql, List<Object> params,
                                             long studentId, Long problemId) {
        sql.append(" AND s.student_id = ?");
        params.add(studentId);
        if (problemId != null) {
            sql.append(" AND s.problem_id = ?");
            params.add(problemId);
        }
    }

    private static StudentSubmissionView mapStudentSubmission(ResultSet resultSet)
            throws SQLException {
        return new StudentSubmissionView(
                resultSet.getLong("id"),
                resultSet.getLong("problem_id"),
                resultSet.getString("title"),
                resultSet.getString("status"),
                Jdbc.getInstant(resultSet, "created_at").toEpochMilli(),
                nullableLong(resultSet, "elapsed_ms"),
                nullableInt(resultSet, "heap_peak_mb"),
                nullableInt(resultSet, "rss_peak_mb"),
                nullableInt(resultSet, "total_cases"),
                nullableInt(resultSet, "passed_cases"));
    }

    private static final String TEACHER_SUBMISSION_SELECT =
            "SELECT s.id, u.account, u.display_name, s.problem_id, p.title, s.status, s.created_at,"
                    + " r.elapsed_ms, r.heap_peak_mb, r.rss_peak_mb, r.total_cases, r.passed_cases"
                    + " FROM submission s"
                    + " JOIN problem p ON p.id = s.problem_id AND p.created_by = ?"
                    + " JOIN app_user u ON u.id = s.student_id"
                    + " LEFT JOIN judge_record r ON r.id ="
                    + " (SELECT MAX(r2.id) FROM judge_record r2 WHERE r2.submission_id = s.id)"
                    + " WHERE 1 = 1";

    private static void appendTeacherFilters(StringBuilder sql, List<Object> params, long teacherId,
                                             Long problemId, String studentAccount,
                                             JudgeStatus status) {
        params.add(teacherId);
        if (problemId != null) {
            sql.append(" AND s.problem_id = ?");
            params.add(problemId);
        }
        if (studentAccount != null && !studentAccount.isBlank()) {
            sql.append(" AND u.account = ?");
            params.add(studentAccount.trim());
        }
        if (status != null) {
            sql.append(" AND s.status = ?");
            params.add(status.name());
        }
    }

    private static int bind(PreparedStatement statement, List<Object> params, int startIndex)
            throws SQLException {
        int index = startIndex;
        for (Object param : params) {
            if (param instanceof Long value) {
                statement.setLong(index++, value);
            } else {
                statement.setString(index++, String.valueOf(param));
            }
        }
        return index;
    }

    private static TeacherSubmissionView mapTeacherSubmission(ResultSet resultSet)
            throws SQLException {
        return new TeacherSubmissionView(
                resultSet.getLong("id"),
                resultSet.getString("account"),
                resultSet.getString("display_name"),
                resultSet.getLong("problem_id"),
                resultSet.getString("title"),
                resultSet.getString("status"),
                Jdbc.getInstant(resultSet, "created_at").toEpochMilli(),
                nullableLong(resultSet, "elapsed_ms"),
                nullableInt(resultSet, "heap_peak_mb"),
                nullableInt(resultSet, "rss_peak_mb"),
                nullableInt(resultSet, "total_cases"),
                nullableInt(resultSet, "passed_cases"));
    }

    private static Long nullableLong(ResultSet resultSet, String column) throws SQLException {
        long value = resultSet.getLong(column);
        return resultSet.wasNull() ? null : value;
    }

    private static List<Submission> readSubmissions(PreparedStatement statement) throws SQLException {
        try (ResultSet resultSet = statement.executeQuery()) {
            List<Submission> submissions = new ArrayList<>();
            while (resultSet.next()) {
                submissions.add(mapSubmission(resultSet));
            }
            return submissions;
        }
    }

    private static Submission mapSubmission(ResultSet resultSet) throws SQLException {
        return new Submission(
                resultSet.getLong("id"),
                resultSet.getLong("student_id"),
                resultSet.getLong("problem_id"),
                resultSet.getLong("version_id"),
                resultSet.getString("code"),
                resultSet.getString("code_hash"),
                resultSet.getString("language"),
                JudgeStatus.valueOf(resultSet.getString("status")),
                Jdbc.getInstant(resultSet, "created_at"),
                Jdbc.getInstant(resultSet, "updated_at"));
    }

    private static JudgeRecord mapRecord(ResultSet resultSet) throws SQLException {
        return new JudgeRecord(
                resultSet.getLong("id"),
                resultSet.getLong("submission_id"),
                resultSet.getLong("version_id"),
                JudgeStatus.valueOf(resultSet.getString("overall_status")),
                resultSet.getInt("total_cases"),
                resultSet.getInt("passed_cases"),
                resultSet.getLong("elapsed_ms"),
                nullableInt(resultSet, "heap_peak_mb"),
                nullableInt(resultSet, "rss_peak_mb"),
                resultSet.getString("error_code"),
                Jdbc.getInstant(resultSet, "started_at"),
                Jdbc.getInstant(resultSet, "finished_at"));
    }

    private static CaseResult mapCaseResult(ResultSet resultSet) throws SQLException {
        return new CaseResult(
                resultSet.getLong("id"),
                resultSet.getLong("judge_record_id"),
                resultSet.getInt("case_no"),
                CaseResultStatus.valueOf(resultSet.getString("status")),
                resultSet.getLong("elapsed_ms"),
                nullableInt(resultSet, "heap_peak_mb"),
                nullableInt(resultSet, "rss_peak_mb"),
                resultSet.getString("reason_code"));
    }

    private static Integer nullableInt(ResultSet resultSet, String column) throws SQLException {
        int value = resultSet.getInt(column);
        return resultSet.wasNull() ? null : value;
    }
}
