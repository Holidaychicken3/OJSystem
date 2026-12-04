package com.ojsystem.server.student;

import com.ojsystem.common.api.ErrorResponse;
import com.ojsystem.common.api.LoginResponse;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.model.DataSourceType;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemStatus;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.Submission;
import com.ojsystem.common.model.TestCase;
import com.ojsystem.common.model.User;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.ServerContext;
import com.ojsystem.server.ai.AiConfig;
import com.ojsystem.server.ai.AiModelClient;
import com.ojsystem.server.dao.ProblemDao;
import com.ojsystem.server.dao.SubmissionDao;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.Fixtures;
import com.ojsystem.server.testing.AuthTestSupport;
import com.ojsystem.server.testing.HttpTestSupport;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** 学生端集成测试装配。 */
public final class StudentTestSupport {

    public record Account(long id, String account, String token) {
    }

    public static ServerContext context(ConnectionProvider provider) {
        return AuthTestSupport.context(provider);
    }

    public static ServerContext context(ConnectionProvider provider, AiConfig aiConfig,
                                        AiModelClient aiModelClient) {
        return AuthTestSupport.context(provider, aiConfig, aiModelClient);
    }

    public static ApiServer start(ServerContext context) {
        try {
            return ApiServer.start(0, context);
        } catch (IOException e) {
            throw new IllegalStateException("启动测试服务端失败", e);
        }
    }

    public static Account createAndLogin(ConnectionProvider provider, int port, String account,
                                         Role role) throws IOException, InterruptedException {
        User user = AuthTestSupport.createUser(provider, account, role, "计科2401", true);
        LoginResponse login = HttpTestSupport.loginOk(port, account, AuthTestSupport.PASSWORD);
        return new Account(user.id(), account, login.token());
    }

    public static Problem publishProblem(ConnectionProvider provider, long teacherId,
                                         String title, String knowledge, String difficulty,
                                         int caseCount) {
        ProblemDao problemDao = new ProblemDao(provider);
        Problem problem = problemDao.insert(new Problem(null, title, "# 题面\n请输入并输出",
                "输入说明", "输出说明", "输入:\n1 2\n输出:\n3", knowledge, difficulty,
                ProblemStatus.PUBLISHED, null, teacherId, null, null));
        problemDao.publishVersion(Fixtures.version(problem.id(), teacherId, 1, caseCount),
                Fixtures.cases(caseCount), null);
        return problemDao.findById(problem.id()).orElseThrow();
    }

    public static Problem publishProblemWithCases(ConnectionProvider provider, long teacherId,
                                                  String title, String knowledge,
                                                  String difficulty, List<TestCase> cases) {
        ProblemDao problemDao = new ProblemDao(provider);
        Problem problem = problemDao.insert(new Problem(null, title, "# 题面\n请输入并输出",
                "输入说明", "输出说明", "输入:\n1 2\n输出:\n3", knowledge, difficulty,
                ProblemStatus.PUBLISHED, null, teacherId, null, null));
        List<TestCase> normalized = new ArrayList<>();
        int index = 1;
        for (TestCase testCase : cases) {
            normalized.add(new TestCase(testCase.id(), 0L, index++, testCase.inputText(),
                    testCase.expectedOutput(), DataSourceType.IMPORTED, testCase.inputHash(),
                    testCase.expectedHash()));
        }
        problemDao.publishVersion(Fixtures.version(problem.id(), teacherId, 1, normalized.size()),
                normalized, null);
        return problemDao.findById(problem.id()).orElseThrow();
    }

    public static Submission submit(ConnectionProvider provider, long studentId, Problem problem,
                                    String hash, JudgeStatus status) {
        SubmissionDao submissionDao = new SubmissionDao(provider);
        Submission submission = submissionDao.insert(Fixtures.submission(
                studentId, problem.id(), problem.currentVersionId(), "code-" + hash, hash));
        if (status != null && status != JudgeStatus.QUEUED) {
            submissionDao.updateStatus(submission.id(), status, Instant.now());
        }
        return submission;
    }

    public static String errorCode(HttpResponse<String> response) {
        return Json.read(response.body(), ErrorResponse.class).code();
    }

    private StudentTestSupport() {
    }
}
