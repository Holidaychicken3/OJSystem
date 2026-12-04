package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.StudentSubmissionPage;
import com.ojsystem.common.api.StudentSubmissionView;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.Submission;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.ServerContext;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.student.StudentTestSupport;
import com.ojsystem.server.student.StudentTestSupport.Account;
import com.ojsystem.server.testing.HttpTestSupport;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** FR-S-08 提交历史。 */
class FR_S_08_SubmissionHistoryIT {

    private ConnectionProvider provider;
    private ServerContext context;
    private ApiServer server;
    private Account teacher;
    private Account student;
    private Account other;
    private Problem problemOne;
    private Problem problemTwo;
    private Submission lastSubmission;

    @BeforeAll
    static void prepare() {
        TestDatabase.prepare();
    }

    @BeforeEach
    void setUp() throws Exception {
        TestDatabase.clearData();
        provider = TestDatabase.provider();
        context = StudentTestSupport.context(provider);
        server = StudentTestSupport.start(context);
        teacher = StudentTestSupport.createAndLogin(provider, server.port(), "T1001", Role.TEACHER);
        student = StudentTestSupport.createAndLogin(provider, server.port(), "S1", Role.STUDENT);
        other = StudentTestSupport.createAndLogin(provider, server.port(), "S2", Role.STUDENT);
        problemOne = StudentTestSupport.publishProblem(provider, teacher.id(), "题一", "数组",
                "EASY", 1);
        problemTwo = StudentTestSupport.publishProblem(provider, teacher.id(), "题二", "字符串",
                "HARD", 1);
        for (int i = 1; i <= 20; i++) {
            Submission submission = StudentTestSupport.submit(provider, student.id(), problemOne,
                    "p1-" + i, JudgeStatus.WRONG_ANSWER);
            if (i == 20) {
                lastSubmission = submission;
            }
        }
        for (int i = 1; i <= 5; i++) {
            StudentTestSupport.submit(provider, student.id(), problemTwo, "p2-" + i,
                    JudgeStatus.ACCEPTED);
        }
        new com.ojsystem.server.dao.SubmissionDao(provider)
                .updateStatus(lastSubmission.id(), JudgeStatus.SYSTEM_ERROR, null);
    }

    @AfterEach
    void tearDown() {
        server.stop();
    }

    @Test
    void t08_1_pagesTwentyAndOrdersDescending() throws Exception {
        StudentSubmissionPage first = page(student.token(), "?page=1");
        assertEquals(1, first.page());
        assertEquals(20, first.size());
        assertEquals(25, first.total());
        assertEquals(20, first.items().size());
        assertTrue(first.items().get(0).submissionId() > first.items().get(1).submissionId());
        assertNotNull(first.items().get(0).problemTitle());
        assertEquals("SYSTEM_ERROR", first.items().stream()
                .filter(item -> item.submissionId() == lastSubmission.id())
                .findFirst().orElseThrow().status());

        StudentSubmissionPage second = page(student.token(), "?page=2");
        assertEquals(5, second.items().size());
    }

    @Test
    void t08_2_filtersByProblem() throws Exception {
        StudentSubmissionPage page = page(student.token(), "?problemId=" + problemTwo.id());
        assertEquals(5, page.total());
        assertTrue(page.items().stream()
                .allMatch(item -> item.problemId() == problemTwo.id()));
    }

    @Test
    void t08_3_cannotReadOthersSubmission() throws Exception {
        HttpResponse<String> response = HttpTestSupport.get(server.port(),
                "/api/submissions/" + lastSubmission.id(), other.token());
        assertEquals(404, response.statusCode());
        assertEquals("SUBMISSION_NOT_FOUND", StudentTestSupport.errorCode(response));
    }

    @Test
    void t08_4_systemErrorIsPreserved() throws Exception {
        StudentSubmissionPage page = page(student.token(), "?page=1");
        StudentSubmissionView item = page.items().stream()
                .filter(view -> view.submissionId() == lastSubmission.id())
                .findFirst().orElseThrow();
        assertEquals("SYSTEM_ERROR", item.status());
    }

    @Test
    void invalidPageReturns400() throws Exception {
        HttpResponse<String> response = HttpTestSupport.get(server.port(),
                "/api/submissions?page=0", student.token());
        assertEquals(400, response.statusCode());
        assertEquals("PROTOCOL_INVALID_REQUEST", StudentTestSupport.errorCode(response));
    }

    private StudentSubmissionPage page(String token, String query) throws Exception {
        HttpResponse<String> response = HttpTestSupport.get(server.port(),
                "/api/submissions" + query, token);
        assertEquals(200, response.statusCode(), response.body());
        return Json.read(response.body(), StudentSubmissionPage.class);
    }
}
