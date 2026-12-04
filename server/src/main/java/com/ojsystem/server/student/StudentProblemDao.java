package com.ojsystem.server.student;

import com.ojsystem.common.api.StudentProblemDetail;
import com.ojsystem.common.api.StudentProblemView;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.Jdbc;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** 学生题目查询：已发布题目、通过率与本人状态聚合、详情脱敏。 */
public final class StudentProblemDao {

    private final ConnectionProvider provider;

    public StudentProblemDao(ConnectionProvider provider) {
        this.provider = provider;
    }

    public List<StudentProblemView> listPublished(long studentId, String knowledge,
                                                  String difficulty) {
        return Jdbc.withConnection(provider, connection -> {
            StringBuilder sql = new StringBuilder(
                    "SELECT p.id, p.title, p.difficulty, p.knowledge_points,"
                            + " (SELECT COUNT(DISTINCT s.student_id) FROM submission s"
                            + "   WHERE s.problem_id = p.id) AS submitted_students,"
                            + " (SELECT COUNT(DISTINCT s.student_id) FROM submission s"
                            + "   WHERE s.problem_id = p.id AND s.status = 'ACCEPTED')"
                            + "   AS passed_students,"
                            + " (SELECT COUNT(*) FROM submission s"
                            + "   WHERE s.problem_id = p.id AND s.student_id = ?) AS my_submissions,"
                            + " (SELECT COUNT(*) FROM submission s"
                            + "   WHERE s.problem_id = p.id AND s.student_id = ?"
                            + "   AND s.status = 'ACCEPTED') AS my_accepted"
                            + " FROM problem p"
                            + " WHERE p.status = 'PUBLISHED' AND p.current_version_id IS NOT NULL");
            List<Object> params = new ArrayList<>();
            params.add(studentId);
            params.add(studentId);
            if (difficulty != null && !difficulty.isBlank()) {
                sql.append(" AND p.difficulty = ?");
                params.add(difficulty.trim());
            }
            if (knowledge != null && !knowledge.isBlank()) {
                sql.append(" AND FIND_IN_SET(?, p.knowledge_points) > 0");
                params.add(knowledge.trim());
            }
            sql.append(" ORDER BY p.id");
            try (PreparedStatement statement = connection.prepareStatement(sql.toString())) {
                bind(statement, params, 1);
                try (ResultSet resultSet = statement.executeQuery()) {
                    List<StudentProblemView> views = new ArrayList<>();
                    while (resultSet.next()) {
                        views.add(mapView(resultSet));
                    }
                    return views;
                }
            }
        });
    }

    public Optional<StudentProblemDetail> findDetail(long problemId) {
        return Jdbc.withConnection(provider, connection -> {
            String sql = "SELECT p.id, p.title, p.statement_md, p.input_spec, p.output_spec,"
                    + " p.sample_md, p.knowledge_points, p.difficulty,"
                    + " v.id AS version_id, v.time_limit_ms, v.memory_limit_mb, v.data_source"
                    + " FROM problem p JOIN problem_version v ON v.id = p.current_version_id"
                    + " WHERE p.id = ? AND p.status = 'PUBLISHED'";
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                statement.setLong(1, problemId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    if (!resultSet.next()) {
                        return Optional.empty();
                    }
                    StudentProblemDetail base = new StudentProblemDetail(
                            resultSet.getLong("id"),
                            resultSet.getString("title"),
                            resultSet.getString("statement_md"),
                            resultSet.getString("input_spec"),
                            resultSet.getString("output_spec"),
                            resultSet.getString("sample_md"),
                            resultSet.getString("knowledge_points"),
                            resultSet.getString("difficulty"),
                            resultSet.getInt("time_limit_ms"),
                            resultSet.getInt("memory_limit_mb"),
                            resultSet.getString("data_source"),
                            List.of());
                    long versionId = resultSet.getLong("version_id");
                    return Optional.of(withCases(base, connection, versionId));
                }
            }
        });
    }

    private static StudentProblemDetail withCases(StudentProblemDetail base,
                                                  java.sql.Connection connection,
                                                  long versionId) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(
                "SELECT case_no FROM test_case WHERE version_id = ? ORDER BY case_no")) {
            statement.setLong(1, versionId);
            try (ResultSet resultSet = statement.executeQuery()) {
                List<StudentProblemDetail.CaseSummary> cases = new ArrayList<>();
                while (resultSet.next()) {
                    cases.add(new StudentProblemDetail.CaseSummary(
                            resultSet.getInt("case_no"), false));
                }
                return new StudentProblemDetail(base.id(), base.title(), base.statementMd(),
                        base.inputSpec(), base.outputSpec(), base.sampleMd(),
                        base.knowledgePoints(), base.difficulty(), base.timeLimitMs(),
                        base.memoryLimitMb(), base.dataSource(), cases);
            }
        }
    }

    private static StudentProblemView mapView(ResultSet resultSet) throws SQLException {
        int submitted = resultSet.getInt("submitted_students");
        int passed = resultSet.getInt("passed_students");
        Double passRate = submitted == 0 ? null : (double) passed / submitted;
        boolean solved = resultSet.getInt("my_accepted") > 0;
        boolean attempted = resultSet.getInt("my_submissions") > 0;
        String myStatus = solved ? "SOLVED" : attempted ? "ATTEMPTED" : "NOT_STARTED";
        return new StudentProblemView(
                resultSet.getLong("id"),
                resultSet.getString("title"),
                resultSet.getString("difficulty"),
                resultSet.getString("knowledge_points"),
                passRate,
                submitted,
                passed,
                myStatus);
    }

    private static void bind(PreparedStatement statement, List<Object> params, int startIndex)
            throws SQLException {
        int index = startIndex;
        for (Object param : params) {
            if (param instanceof Long value) {
                statement.setLong(index++, value);
            } else if (param instanceof Integer value) {
                statement.setInt(index++, value);
            } else {
                statement.setString(index++, String.valueOf(param));
            }
        }
    }
}
