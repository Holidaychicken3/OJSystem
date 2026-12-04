package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.TeacherSummaryView;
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

/** FR-L-06：教师讲题队列 AI 错误类型总结、缓存复用与失败重试。 */
class FR_L_06_TeacherSummaryIT {

    private ConnectionProvider provider;
    private ApiServer server;
    private StubAiModelClient stub;
    private Account teacher;
    private Account otherTeacher;
    private Problem problem;
    private Submission wrong;
    private Submission tle;
    private Submission mle;
    private Submission accepted;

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
        teacher = StudentTestSupport.createAndLogin(provider, server.port(), "T1001", Role.TEACHER);
        otherTeacher = StudentTestSupport.createAndLogin(provider, server.port(), "T1002",
                Role.TEACHER);
        Account s1 = StudentTestSupport.createAndLogin(provider, server.port(), "S1", Role.STUDENT);
        Account s2 = StudentTestSupport.createAndLogin(provider, server.port(), "S2", Role.STUDENT);
        Account s3 = StudentTestSupport.createAndLogin(provider, server.port(), "S3", Role.STUDENT);
        problem = StudentTestSupport.publishProblem(provider, teacher.id(), "A+B", "数组",
                "EASY", 1);
        wrong = StudentTestSupport.submit(provider, s1.id(), problem, "h1", JudgeStatus.WRONG_ANSWER);
        tle = StudentTestSupport.submit(provider, s2.id(), problem, "h2",
                JudgeStatus.TIME_LIMIT_EXCEEDED);
        mle = StudentTestSupport.submit(provider, s2.id(), problem, "h3",
                JudgeStatus.MEMORY_LIMIT_EXCEEDED);
        accepted = StudentTestSupport.submit(provider, s3.id(), problem, "h4", JudgeStatus.ACCEPTED);
    }

    @AfterEach
    void tearDown() {
        server.stop();
    }

    @Test
    void summarisesOnlyFailuresAndReusesCache() throws Exception {
        HttpResponse<String> created = HttpTestSupport.post(server.port(), path(problem.id()),
                teacher.token(), null);
        assertEquals(202, created.statusCode(), created.body());

        TeacherSummaryView view = awaitTerminal();
        assertEquals("SUCCEEDED", view.batchStatus());
        assertEquals(3, view.items().size());
        assertTrue(view.items().stream().noneMatch(item ->
                item.submissionId() == accepted.id()));
        assertTrue(view.items().stream().allMatch(item ->
                "NULL_POINTER".equals(item.label()) && "SUCCEEDED".equals(item.status())));
        assertFalse(view.items().get(0).evidenceLines().isEmpty());
        assertEquals(3, stub.calls());

        HttpResponse<String> cached = HttpTestSupport.post(server.port(), path(problem.id()),
                teacher.token(), null);
        assertEquals(200, cached.statusCode());
        assertEquals(3, stub.calls());
        assertFalse(cached.body().contains("测试-"));
        assertFalse(cached.body().contains("S1"));
    }

    @Test
    void retriesOnlyFailedItems() throws Exception {
        stub.failWith(new AiCallException("AI_UNAVAILABLE", "模型不可用"));
        HttpTestSupport.post(server.port(), path(problem.id()), teacher.token(), null);
        assertEquals("FAILED", awaitTerminal().batchStatus());
        assertEquals(3, stub.calls());

        stub.respondWith(AnalysisSamples.OK_JSON);
        HttpResponse<String> retried = HttpTestSupport.post(server.port(), path(problem.id()),
                teacher.token(), null);
        assertEquals(202, retried.statusCode());
        assertEquals("SUCCEEDED", awaitTerminal().batchStatus());
        assertEquals(6, stub.calls());
    }

    @Test
    void otherTeacherIsForbidden() throws Exception {
        HttpResponse<String> response = HttpTestSupport.post(server.port(), path(problem.id()),
                otherTeacher.token(), null);
        assertEquals(403, response.statusCode());
        assertEquals("AUTH_FORBIDDEN", StudentTestSupport.errorCode(response));
    }

    private TeacherSummaryView awaitTerminal() throws Exception {
        for (int i = 0; i < 80; i++) {
            HttpResponse<String> response = HttpTestSupport.get(server.port(),
                    path(problem.id()), teacher.token());
            assertEquals(200, response.statusCode(), response.body());
            TeacherSummaryView view = Json.read(response.body(), TeacherSummaryView.class);
            if (List.of("SUCCEEDED", "FAILED", "PARTIAL", "EMPTY").contains(view.batchStatus())) {
                return view;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("教师总结批次未结束");
    }

    private static String path(long problemId) {
        return "/api/teacher/talk-queue/" + problemId + "/ai-summary";
    }

    private static AiConfig aiConfig() {
        return new AiConfig(true, "http://localhost:1", "", "stub-model",
                Duration.ofSeconds(5), 0, 1, 60_000, 50);
    }
}
