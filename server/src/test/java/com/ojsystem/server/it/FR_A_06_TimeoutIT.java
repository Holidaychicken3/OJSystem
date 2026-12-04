package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.ojsystem.common.api.AnalysisTaskView;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.Submission;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.ServerContext;
import com.ojsystem.server.ai.AiCallException;
import com.ojsystem.server.ai.AiConfig;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.student.StudentTestSupport;
import com.ojsystem.server.student.StudentTestSupport.Account;
import com.ojsystem.server.testing.HttpTestSupport;
import com.ojsystem.server.testing.StubAiModelClient;
import com.ojsystem.server.testing.StubAiModelClient.AnalysisSamples;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** FR-A-06：超时降级与失败状态持久化。 */
class FR_A_06_TimeoutIT {

    private ConnectionProvider provider;
    private ApiServer server;
    private StubAiModelClient stub;
    private Account student;
    private Problem problem;

    @BeforeAll
    static void prepare() {
        TestDatabase.prepare();
    }

    @BeforeEach
    void setUp() throws Exception {
        TestDatabase.clearData();
        provider = TestDatabase.provider();
        stub = new StubAiModelClient();
        ServerContext context = StudentTestSupport.context(provider, aiConfig(), stub);
        server = StudentTestSupport.start(context);
        Account teacher = StudentTestSupport.createAndLogin(provider, server.port(), "T1001",
                Role.TEACHER);
        student = StudentTestSupport.createAndLogin(provider, server.port(), "S1", Role.STUDENT);
        problem = StudentTestSupport.publishProblem(provider, teacher.id(), "A+B", "数组",
                "EASY", 1);
    }

    @AfterEach
    void tearDown() {
        server.stop();
    }

    @Test
    void timeoutBecomesTimeoutStateWithErrorCode() throws Exception {
        stub.failWith(new AiCallException("AI_TIMEOUT", "模型调用超时"));
        Submission submission = StudentTestSupport.submit(provider, student.id(), problem,
                "hash-timeout", JudgeStatus.WRONG_ANSWER);

        HttpTestSupport.post(server.port(), path(submission.id()), student.token(), null);
        AnalysisTaskView view = awaitTerminal(submission.id());
        assertEquals("TIMEOUT", view.status());
        assertNotNull(view.result());
        assertEquals("AI_TIMEOUT", view.result().errorCode());
    }

    @Test
    void unavailableModelBecomesFailedState() throws Exception {
        stub.failWith(new AiCallException("AI_UNAVAILABLE", "模型不可用"));
        Submission submission = StudentTestSupport.submit(provider, student.id(), problem,
                "hash-fail", JudgeStatus.WRONG_ANSWER);

        HttpTestSupport.post(server.port(), path(submission.id()), student.token(), null);
        AnalysisTaskView view = awaitTerminal(submission.id());
        assertEquals("FAILED", view.status());
        assertNotNull(view.result());
        assertEquals("AI_UNAVAILABLE", view.result().errorCode());
    }

    @Test
    void failedTaskCanBeRetriedAfterModelRecovers() throws Exception {
        stub.failWith(new AiCallException("AI_UNAVAILABLE", "模型不可用"));
        Submission submission = StudentTestSupport.submit(provider, student.id(), problem,
                "hash-retry", JudgeStatus.WRONG_ANSWER);
        HttpTestSupport.post(server.port(), path(submission.id()), student.token(), null);
        assertEquals("FAILED", awaitTerminal(submission.id()).status());

        stub.respondWith(AnalysisSamples.OK_JSON);
        HttpResponse<String> retried = HttpTestSupport.post(server.port(),
                path(submission.id()), student.token(), null);
        assertEquals(202, retried.statusCode());
        assertEquals("SUCCEEDED", awaitTerminal(submission.id()).status());
    }

    private AnalysisTaskView awaitTerminal(long submissionId) throws Exception {
        for (int i = 0; i < 50; i++) {
            HttpResponse<String> response = HttpTestSupport.get(server.port(),
                    path(submissionId), student.token());
            AnalysisTaskView view = Json.read(response.body(), AnalysisTaskView.class);
            if (List.of("SUCCEEDED", "FAILED", "TIMEOUT").contains(view.status())) {
                return view;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("分析任务未结束");
    }

    private static String path(long submissionId) {
        return "/api/student/submissions/" + submissionId + "/analysis";
    }

    private static AiConfig aiConfig() {
        return new AiConfig(true, "http://localhost:1", "", "stub-model",
                Duration.ofSeconds(5), 0, 1, 60_000, 50);
    }
}
