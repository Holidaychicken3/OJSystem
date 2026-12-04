package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.ojsystem.common.api.SubmitResponse;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.protocol.ServerEvent;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.ServerContext;
import com.ojsystem.server.auth.Session;
import com.ojsystem.server.dao.SubmissionDao;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.Fixtures;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.sse.EventHub;
import com.ojsystem.server.student.StudentTestSupport;
import com.ojsystem.server.student.StudentTestSupport.Account;
import com.ojsystem.server.testing.HttpTestSupport;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** FR-S-06 判题状态 SSE 推送（出站事件表 + 投递器）。 */
class FR_S_06_StatusEventsIT {

    private ConnectionProvider provider;
    private ServerContext context;
    private ApiServer server;
    private Account teacher;
    private Account student;
    private Account other;
    private Problem problem;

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
        problem = StudentTestSupport.publishProblem(provider, teacher.id(), "两数之和", "数组",
                "EASY", 2);
        // 关闭自动轮询，改为测试内显式 pollOnce，避免时间抖动
        context.studentEventPoller().close();
    }

    @AfterEach
    void tearDown() {
        server.stop();
    }

    @Test
    void t06_1_pushesQueuedAndJudgeTransitionsInOrder() throws Exception {
        Session session = context.authService().requireSession(student.token());
        Session otherSession = context.authService().requireSession(other.token());
        EventHub.Subscription subscription = context.eventHub().subscribe(session, 0);
        EventHub.Subscription otherSubscription = context.eventHub().subscribe(otherSession, 0);

        HttpResponse<String> response = HttpTestSupport.post(server.port(), "/api/submissions",
                student.token(), Map.of("problemId", problem.id(),
                        "code", "public class Main {}"));
        assertEquals(200, response.statusCode(), response.body());
        long submissionId = Json.read(response.body(), SubmitResponse.class).submissionId();

        context.studentEventPoller().pollOnce();
        ServerEvent queued = next(subscription);
        assertNotNull(queued);
        assertEquals(ServerEvent.SUBMISSION_STATUS, queued.type());
        assertEquals(submissionId, number(queued, "submissionId"));
        assertEquals(problem.id(), number(queued, "problemId"));
        assertEquals("QUEUED", queued.data().get("status"));

        SubmissionDao dao = new SubmissionDao(provider);
        dao.updateStatusIfCurrent(submissionId, JudgeStatus.QUEUED, JudgeStatus.COMPILING, null);
        dao.updateStatusIfCurrent(submissionId, JudgeStatus.COMPILING, JudgeStatus.RUNNING, null);
        dao.updateStatusIfCurrent(submissionId, JudgeStatus.RUNNING, JudgeStatus.JUDGING, null);
        dao.saveJudgeResult(Fixtures.judgeRecord(submissionId, problem.currentVersionId()),
                Fixtures.caseResults(2), JudgeStatus.ACCEPTED);

        context.studentEventPoller().pollOnce();
        List<String> statuses = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            ServerEvent event = next(subscription);
            assertNotNull(event, "缺少第 " + (i + 1) + " 个状态事件");
            statuses.add(String.valueOf(event.data().get("status")));
            assertEquals(ServerEvent.SUBMISSION_STATUS, event.type());
        }
        assertEquals(List.of("COMPILING", "RUNNING", "JUDGING", "ACCEPTED"), statuses);

        assertNull(next(otherSubscription), "事件不应投递给其他学生");

        context.studentEventPoller().pollOnce();
        assertNull(next(subscription), "重复轮询不应重复投递");
    }

    private static ServerEvent next(EventHub.Subscription subscription) throws Exception {
        ServerEvent event = subscription.poll(1000);
        if (event != null && event.id() == 0) {
            return next(subscription);
        }
        return event;
    }

    private static long number(ServerEvent event, String key) {
        return ((Number) event.data().get(key)).longValue();
    }
}
