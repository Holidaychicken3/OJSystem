package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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

/** FR-A-03：分析结果按「提交编号 + 代码哈希」缓存，不同提交不互相命中。 */
class FR_A_03_CacheIT {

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
    void sameCodeDifferentSubmissionsDoNotShareCache() throws Exception {
        Submission first = StudentTestSupport.submit(provider, student.id(), problem,
                "same-hash", JudgeStatus.WRONG_ANSWER);
        Submission second = StudentTestSupport.submit(provider, student.id(), problem,
                "same-hash", JudgeStatus.WRONG_ANSWER);

        AnalysisTaskView firstView = requestAndAwait(first.id());
        assertEquals(1, stub.calls());
        AnalysisTaskView secondView = requestAndAwait(second.id());
        assertEquals(2, stub.calls());
        assertNotEquals(firstView.analysisId(), secondView.analysisId());
        assertNotNull(firstView.result());
        assertNotNull(secondView.result());
    }

    @Test
    void repeatRequestHitsCache() throws Exception {
        Submission submission = StudentTestSupport.submit(provider, student.id(), problem,
                "hash-cache", JudgeStatus.WRONG_ANSWER);
        requestAndAwait(submission.id());
        assertEquals(1, stub.calls());

        HttpResponse<String> cached = HttpTestSupport.post(server.port(),
                path(submission.id()), student.token(), null);
        assertEquals(200, cached.statusCode());
        AnalysisTaskView view = Json.read(cached.body(), AnalysisTaskView.class);
        assertTrue(view.cached());
        assertEquals(1, stub.calls());
    }

    private AnalysisTaskView requestAndAwait(long submissionId) throws Exception {
        HttpResponse<String> created = HttpTestSupport.post(server.port(),
                path(submissionId), student.token(), null);
        assertTrue(created.statusCode() == 202 || created.statusCode() == 200, created.body());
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
