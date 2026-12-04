package com.ojsystem.server.teacher;

import com.ojsystem.common.api.CaseFilePayload;
import com.ojsystem.common.api.ErrorResponse;
import com.ojsystem.common.api.LoginResponse;
import com.ojsystem.common.api.ProblemUpsertRequest;
import com.ojsystem.common.api.ScriptPayload;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.User;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.ServerContext;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.judge.JudgeConfig;
import com.ojsystem.server.judge.sandbox.SandboxReadiness;
import com.ojsystem.server.testing.AuthTestSupport;
import com.ojsystem.server.testing.HttpTestSupport;
import java.io.IOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.junit.jupiter.api.Assumptions;

/** 教师端集成测试装配。 */
public final class TeacherTestSupport {

    public record Account(long id, String account, String token) {
    }

    public static ApiServer start(ConnectionProvider provider) {
        try {
            ServerContext context = AuthTestSupport.context(provider);
            return ApiServer.start(0, context);
        } catch (IOException e) {
            throw new IllegalStateException("启动测试服务端失败", e);
        }
    }

    public static Account createAndLogin(ConnectionProvider provider, int port, String account,
                                         Role role) throws IOException, InterruptedException {
        User user = AuthTestSupport.createUser(provider, account, role, "2024-1", true);
        LoginResponse login = HttpTestSupport.loginOk(port, account, AuthTestSupport.PASSWORD);
        return new Account(user.id(), account, login.token());
    }

    public static ProblemUpsertRequest problem(String title) {
        return new ProblemUpsertRequest(title, "# 题面\n输入两个整数，输出和。",
                "两个整数 a b", "一个整数 a+b", "输入：1 2\n输出：3", "循环,数组", "EASY");
    }

    public static CaseFilePayload caseFile(String name, String content) {
        return new CaseFilePayload(name, Base64.getEncoder()
                .encodeToString(content.getBytes(StandardCharsets.UTF_8)));
    }

    public static ScriptPayload script(String fileName, String source) {
        return new ScriptPayload(fileName, Base64.getEncoder()
                .encodeToString(source.getBytes(StandardCharsets.UTF_8)));
    }

    public static String errorCode(HttpResponse<String> response) {
        return Json.read(response.body(), ErrorResponse.class).code();
    }

    public static <T> T body(HttpResponse<String> response, Class<T> type) {
        return Json.read(response.body(), type);
    }

    public static void assumeSandboxReady() {
        SandboxReadiness.CheckResult check = new SandboxReadiness(
                JudgeConfig.fromEnvironment()).check();
        Assumptions.assumeTrue(check.ready(), "沙箱未就绪，跳过实际执行：" + check.message());
    }

    private TeacherTestSupport() {
    }
}
