package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.TeacherSubmissionDetail;
import com.ojsystem.common.api.TeacherSubmissionPage;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.Submission;
import com.ojsystem.common.model.User;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.dao.SubmissionDao;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.Jdbc;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.judge.JudgeTestSupport;
import com.ojsystem.server.teacher.TeacherTestSupport;
import com.ojsystem.server.testing.HttpTestSupport;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** FR-T-13 教师提交记录：筛选、分页、越权与隐藏用例。 */
class FR_T_13_TeacherSubmissionsIT {

    private ConnectionProvider provider;
    private ApiServer server;
    private TeacherTestSupport.Account teacher;
    private TeacherTestSupport.Account otherTeacher;
    private Problem problem;
    private ProblemVersion version;
    private User studentA;
    private User studentB;

    @BeforeAll
    static void prepareDatabase() {
        TestDatabase.prepare();
    }

    @BeforeEach
    void setUp() throws Exception {
        TestDatabase.clearData();
        provider = TestDatabase.provider();
        server = TeacherTestSupport.start(provider);
        teacher = TeacherTestSupport.createAndLogin(provider, server.port(), "T13001", Role.TEACHER);
        otherTeacher = TeacherTestSupport.createAndLogin(provider, server.port(), "T13002",
                Role.TEACHER);
        studentA = JudgeTestSupport.student(provider, "S13001");
        studentB = JudgeTestSupport.student(provider, "S13002");
        problem = JudgeTestSupport.problem(provider, teacher.id(), "提交查询题");
        version = JudgeTestSupport.version(provider, problem.id(), teacher.id(), 1000, 256,
                "public class Checker {}", List.<String[]>of(new String[]{"1 2", "3"}));
        seedTwentySubmissions();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    private void seedTwentySubmissions() {
        SubmissionDao dao = new SubmissionDao(provider);
        for (int i = 1; i <= 20; i++) {
            long studentId = i % 2 == 0 ? studentA.id() : studentB.id();
            Submission submission = JudgeTestSupport.queuedSubmission(provider, studentId,
                    problem.id(), version.id(), "code-" + i);
            dao.updateStatus(submission.id(),
                    i <= 6 ? JudgeStatus.WRONG_ANSWER : JudgeStatus.ACCEPTED, Instant.now());
        }
    }

    @Test
    void t13_1_shouldListAndPaginate() throws Exception {
        HttpResponse<String> response = HttpTestSupport.get(server.port(),
                "/api/teacher/submissions?problemId=" + problem.id() + "&page=1", teacher.token());
        assertEquals(200, response.statusCode(), response.body());
        TeacherSubmissionPage page = TeacherTestSupport.body(response,
                TeacherSubmissionPage.class);
        assertEquals(20, page.total());
        assertEquals(20, page.items().size());
        assertEquals(20, page.size());
        assertTrue(page.items().get(0).studentAccount().startsWith("S"));
    }

    @Test
    void t13_2_shouldCombineStatusAndAccountFilters() throws Exception {
        HttpResponse<String> response = HttpTestSupport.get(server.port(),
                "/api/teacher/submissions?problemId=" + problem.id()
                        + "&status=WRONG_ANSWER&studentAccount=" + studentA.account(),
                teacher.token());
        TeacherSubmissionPage page = TeacherTestSupport.body(response,
                TeacherSubmissionPage.class);
        assertTrue(page.items().stream().allMatch(item ->
                "WRONG_ANSWER".equals(item.status())
                        && studentA.account().equals(item.studentAccount())));
        assertEquals(3, page.total());
    }

    @Test
    void t13_3_otherTeacherCannotQuery() throws Exception {
        HttpResponse<String> response = HttpTestSupport.get(server.port(),
                "/api/teacher/submissions?problemId=" + problem.id(), otherTeacher.token());
        assertEquals(403, response.statusCode());
        assertEquals("AUTH_FORBIDDEN", TeacherTestSupport.errorCode(response));
    }

    @Test
    void t13_4_detailShouldIncludeHiddenCases() throws Exception {
        Submission submission = JudgeTestSupport.queuedSubmission(provider, studentA.id(),
                problem.id(), version.id(), "code-detail");
        long recordId = Jdbc.withConnection(provider, connection -> Jdbc.insert(connection,
                "INSERT INTO judge_record (submission_id, version_id, overall_status,"
                        + " total_cases, passed_cases, elapsed_ms, heap_peak_mb, rss_peak_mb,"
                        + " error_code, started_at, finished_at)"
                        + " VALUES (?, ?, 'WRONG_ANSWER', 1, 0, 120, 20, 40, 'NONE', ?, ?)",
                statement -> {
                    statement.setLong(1, submission.id());
                    statement.setLong(2, version.id());
                    Jdbc.setInstant(statement, 3, Instant.now());
                    Jdbc.setInstant(statement, 4, Instant.now());
                }));
        Jdbc.withConnection(provider, connection -> Jdbc.insert(connection,
                "INSERT INTO case_result (judge_record_id, case_no, status, elapsed_ms,"
                        + " heap_peak_mb, rss_peak_mb, reason_code)"
                        + " VALUES (?, 1, 'FAILED', 30, 10, 20, 'WRONG_ANSWER')",
                statement -> statement.setLong(1, recordId)));

        HttpResponse<String> response = HttpTestSupport.get(server.port(),
                "/api/teacher/submissions/" + submission.id(), teacher.token());
        assertEquals(200, response.statusCode(), response.body());
        TeacherSubmissionDetail detail = TeacherTestSupport.body(response,
                TeacherSubmissionDetail.class);
        assertEquals(1, detail.cases().size());
        assertEquals("1 2", detail.cases().get(0).inputText());
        assertEquals("3", detail.cases().get(0).expectedOutput());
    }

    @Test
    void t13_5_studentCannotUseTeacherApi() throws Exception {
        TeacherTestSupport.Account student = TeacherTestSupport.createAndLogin(provider,
                server.port(), "S13003", Role.STUDENT);
        HttpResponse<String> response = HttpTestSupport.get(server.port(),
                "/api/teacher/submissions", student.token());
        assertEquals(403, response.statusCode());
    }
}
