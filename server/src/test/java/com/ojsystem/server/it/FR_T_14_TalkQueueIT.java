package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.TalkQueueItem;
import com.ojsystem.common.api.TalkQueueResponse;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.Submission;
import com.ojsystem.common.model.User;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.dao.SubmissionDao;
import com.ojsystem.server.db.ConnectionProvider;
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

/** FR-T-14 讲题队列统计（不含 AI 总结）。 */
class FR_T_14_TalkQueueIT {

    private ConnectionProvider provider;
    private ApiServer server;
    private TeacherTestSupport.Account teacher;
    private TeacherTestSupport.Account otherTeacher;

    @BeforeAll
    static void prepareDatabase() {
        TestDatabase.prepare();
    }

    @BeforeEach
    void setUp() throws Exception {
        TestDatabase.clearData();
        provider = TestDatabase.provider();
        server = TeacherTestSupport.start(provider);
        teacher = TeacherTestSupport.createAndLogin(provider, server.port(), "T14001", Role.TEACHER);
        otherTeacher = TeacherTestSupport.createAndLogin(provider, server.port(), "T14002",
                Role.TEACHER);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    private Problem problemWithRate(String title, int total, int failed, String accountPrefix,
                                    JudgeStatus failedStatus) {
        SubmissionDao dao = new SubmissionDao(provider);
        Problem problem = JudgeTestSupport.problem(provider, teacher.id(), title);
        ProblemVersion version = JudgeTestSupport.version(provider, problem.id(), teacher.id(),
                1000, 256, "public class Checker {}", List.<String[]>of(new String[]{"1", "1"}));
        for (int i = 1; i <= total; i++) {
            User student = JudgeTestSupport.student(provider, accountPrefix + i);
            Submission submission = JudgeTestSupport.queuedSubmission(provider, student.id(),
                    problem.id(), version.id(), "code-" + accountPrefix + i);
            dao.updateStatus(submission.id(),
                    i <= failed ? failedStatus : JudgeStatus.ACCEPTED, Instant.now());
        }
        return problem;
    }

    private TalkQueueResponse queue(String token) throws Exception {
        HttpResponse<String> response = HttpTestSupport.get(server.port(),
                "/api/teacher/talk-queue", token);
        assertEquals(200, response.statusCode(), response.body());
        return TeacherTestSupport.body(response, TalkQueueResponse.class);
    }

    private TalkQueueItem item(TalkQueueResponse response, long problemId) {
        return response.items().stream()
                .filter(item -> item.problemId() == problemId).findFirst().orElseThrow();
    }

    @Test
    void t14_1_sixOfTwentyShouldBeSuggested() throws Exception {
        Problem problem = problemWithRate("30% 题", 20, 6, "A14", JudgeStatus.WRONG_ANSWER);
        TalkQueueItem item = item(queue(teacher.token()), problem.id());
        assertEquals(20, item.submittedStudents());
        assertEquals(6, item.failedStudents());
        assertEquals(0.30, item.failureRate(), 0.0001);
        assertTrue(item.suggested());
    }

    @Test
    void t14_2_twentyFivePercentShouldNotBeSuggested() throws Exception {
        Problem problem = problemWithRate("25% 题", 20, 5, "B14", JudgeStatus.WRONG_ANSWER);
        TalkQueueItem item = item(queue(teacher.token()), problem.id());
        assertEquals(0.25, item.failureRate(), 0.0001);
        assertFalse(item.suggested());
    }

    @Test
    void t14_3_passedLaterStillCountsAsFailed() throws Exception {
        Problem problem = problemWithRate("先失败后通过", 20, 6, "C14",
                JudgeStatus.WRONG_ANSWER);
        SubmissionDao dao = new SubmissionDao(provider);
        User first = new com.ojsystem.server.dao.UserDao(provider)
                .findByAccount("C141").orElseThrow();
        ProblemVersion version = new com.ojsystem.server.dao.ProblemDao(provider)
                .listVersionsByProblem(problem.id()).get(0);
        Submission extra = JudgeTestSupport.queuedSubmission(provider, first.id(), problem.id(),
                version.id(), "later-pass");
        dao.updateStatus(extra.id(), JudgeStatus.ACCEPTED, Instant.now());
        TalkQueueItem item = item(queue(teacher.token()), problem.id());
        assertEquals(20, item.submittedStudents());
        assertEquals(6, item.failedStudents());
        assertEquals(0.30, item.failureRate(), 0.0001);
    }

    @Test
    void t14_4_compileErrorShouldNotEnterQueue() throws Exception {
        Problem problem = problemWithRate("编译错误题", 5, 5, "D14",
                JudgeStatus.COMPILE_ERROR);
        TalkQueueItem item = item(queue(teacher.token()), problem.id());
        assertEquals(0, item.failedStudents());
        assertEquals(0.0, item.failureRate(), 0.0001);
        assertFalse(item.suggested());
    }

    @Test
    void t14_6_repeatedStatisticsShouldBeStable() throws Exception {
        problemWithRate("稳定题", 20, 6, "E14", JudgeStatus.WRONG_ANSWER);
        TalkQueueResponse first = queue(teacher.token());
        TalkQueueResponse second = queue(teacher.token());
        assertEquals(first.items().size(), second.items().size());
        for (int i = 0; i < first.items().size(); i++) {
            assertEquals(first.items().get(i).problemId(), second.items().get(i).problemId());
            assertEquals(first.items().get(i).failureRate(),
                    second.items().get(i).failureRate(), 0.0001);
        }
    }

    @Test
    void t14_7_queueOnlyContainsOwnProblems() throws Exception {
        problemWithRate("本人题", 20, 6, "F14", JudgeStatus.WRONG_ANSWER);
        assertFalse(queue(teacher.token()).items().isEmpty());
        assertTrue(queue(otherTeacher.token()).items().isEmpty());
    }
}
