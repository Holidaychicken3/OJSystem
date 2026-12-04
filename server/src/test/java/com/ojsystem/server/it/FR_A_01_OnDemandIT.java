package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.AnalysisTaskView;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.Submission;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.ServerContext;
import com.ojsystem.server.ai.AiConfig;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.student.StudentTestSupport;
import com.ojsystem.server.student.StudentTestSupport.Account;
import com.ojsystem.server.testing.HttpTestSupport;
import com.ojsystem.server.testing.StubAiModelClient;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** FR-A-01：学生按需触发、幂等、归属与状态校验。 */
class FR_A_01_OnDemandIT {

    private ConnectionProvider provider;
    private ApiServer server;
    private StubAiModelClient stub;
    private Account teacher;
    private Account student;
    private Account other;
    private Problem problem;
    private Submission submission;

    @BeforeAll
    static void prepare() {
        TestDatabase.prepare();
    }

    @BeforeEach
    void setUp() throws Exception {
        TestDatabase.clearData();
        provider = TestDatabase.provider();
        stub = new StubAiModelClient().delay(200);
        ServerContext context = StudentTestSupport.context(provider, aiConfig(), stub);
        server = StudentTestSupport.start(context);
        teacher = StudentTestSupport.createAndLogin(provider, server.port(), "T1001", Role.TEACHER);
        student = StudentTestSupport.createAndLogin(provider, server.port(), "S1", Role.STUDENT);
        other = StudentTestSupport.createAndLogin(provider, server.port(), "S2", Role.STUDENT);
        problem = StudentTestSupport.publishProblem(provider, teacher.id(), "A+B", "数组",
                "EASY", 1);
        submission = StudentTestSupport.submit(provider, student.id(), problem, "hash-1",
                JudgeStatus.WRONG_ANSWER);
    }

    @AfterEach
    void tearDown() {
        server.stop();
    }

    @Test
    void createsOnlyOnDemandAndReusesTerminalResult() throws Exception {
        HttpResponse<String> before = HttpTestSupport.get(server.port(),
                path(submission.id()), student.token());
        assertEquals(404, before.statusCode());
        assertEquals("ANALYSIS_NOT_FOUND", StudentTestSupport.errorCode(before));
        assertEquals(0, stub.calls());

        HttpResponse<String> created = HttpTestSupport.post(server.port(),
                path(submission.id()), student.token(), null);
        assertEquals(202, created.statusCode(), created.body());
        AnalysisTaskView view = Json.read(created.body(), AnalysisTaskView.class);
        assertTrue(List.of("PENDING", "RUNNING", "SUCCEEDED").contains(view.status()));

        AnalysisTaskView done = awaitTerminal(submission.id(), student.token());
        assertEquals("SUCCEEDED", done.status());
        assertNotNull(done.result());
        assertEquals("OK", done.result().parseStatus());
        assertEquals(1, stub.calls());

        HttpResponse<String> cached = HttpTestSupport.post(server.port(),
                path(submission.id()), student.token(), null);
        assertEquals(200, cached.statusCode());
        assertTrue(Json.read(cached.body(), AnalysisTaskView.class).cached());
        assertEquals(1, stub.calls());
    }

    @Test
    void repeatedClicksDuringRunCreateSingleTask() throws Exception {
        for (int i = 0; i < 5; i++) {
            HttpTestSupport.post(server.port(), path(submission.id()), student.token(), null);
        }
        awaitTerminal(submission.id(), student.token());
        assertEquals(1, stub.calls());
        assertEquals(1, new com.ojsystem.server.dao.AnalysisDao(provider)
                .findBySubmission(submission.id()).size());
    }

    @Test
    void acceptedSubmissionIsNotApplicable() throws Exception {
        Submission accepted = StudentTestSupport.submit(provider, student.id(), problem,
                "hash-acc", JudgeStatus.ACCEPTED);
        HttpResponse<String> response = HttpTestSupport.post(server.port(),
                path(accepted.id()), student.token(), null);
        assertEquals(409, response.statusCode());
        assertEquals("ANALYSIS_NOT_APPLICABLE", StudentTestSupport.errorCode(response));
    }

    @Test
    void cannotAnalyseOthersSubmission() throws Exception {
        HttpResponse<String> response = HttpTestSupport.post(server.port(),
                path(submission.id()), other.token(), null);
        assertEquals(404, response.statusCode());
        assertEquals("SUBMISSION_NOT_FOUND", StudentTestSupport.errorCode(response));
    }

    private AnalysisTaskView awaitTerminal(long submissionId, String token) throws Exception {
        for (int i = 0; i < 50; i++) {
            HttpResponse<String> response = HttpTestSupport.get(server.port(),
                    path(submissionId), token);
            assertEquals(200, response.statusCode(), response.body());
            AnalysisTaskView view = Json.read(response.body(), AnalysisTaskView.class);
            if (List.of("SUCCEEDED", "FAILED", "TIMEOUT").contains(view.status())) {
                return view;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("分析任务未在预期时间内结束");
    }

    private static String path(long submissionId) {
        return "/api/student/submissions/" + submissionId + "/analysis";
    }

    private static AiConfig aiConfig() {
        return new AiConfig(true, "http://localhost:1", "", "stub-model",
                Duration.ofSeconds(5), 0, 1, 60_000, 50);
    }
}
