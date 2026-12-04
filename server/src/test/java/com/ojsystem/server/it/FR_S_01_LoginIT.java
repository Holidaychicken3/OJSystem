package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.ApiPaths;
import com.ojsystem.common.api.ErrorResponse;
import com.ojsystem.common.api.LoginRequest;
import com.ojsystem.common.api.LoginResponse;
import com.ojsystem.common.api.SessionResponse;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.model.AuditLog;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.User;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.ServerContext;
import com.ojsystem.server.auth.AuthService;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.testing.AuthTestSupport;
import com.ojsystem.server.testing.HttpTestSupport;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** FR-S-01 登录与身份识别。 */
class FR_S_01_LoginIT {

    private ConnectionProvider provider;
    private ServerContext context;
    private ApiServer server;
    private User student;

    @BeforeAll
    static void prepareDatabase() {
        TestDatabase.prepare();
    }

    @BeforeEach
    void setUp() {
        TestDatabase.clearData();
        provider = TestDatabase.provider();
        context = AuthTestSupport.context(provider);
        server = startServer();
        student = AuthTestSupport.createUser(provider, "2026001", Role.STUDENT, "计科2401", true);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    void s01_1_loginReturnsTokenRoleAndClass() throws Exception {
        HttpResponse<String> response = login("2026001", AuthTestSupport.PASSWORD);

        assertEquals(200, response.statusCode());
        LoginResponse body = Json.read(response.body(), LoginResponse.class);
        assertNotNull(body.token());
        assertFalse(body.token().isBlank());
        assertEquals("STUDENT", body.user().role());
        assertEquals("计科2401", body.user().className());
        assertEquals("2026001", body.user().account());
        assertTrue(body.expiresAt() > System.currentTimeMillis());
        assertEquals(1, context.sessions().size());
    }

    @Test
    void s01_2_wrongPasswordReturns401BadCredentialsWithoutSession() throws Exception {
        HttpResponse<String> response = login("2026001", "wrong-password");

        assertEquals(401, response.statusCode());
        ErrorResponse error = Json.read(response.body(), ErrorResponse.class);
        assertEquals("AUTH_BAD_CREDENTIALS", error.code());
        assertEquals(0, context.sessions().size());
        assertTrue(audits(AuthService.ACTION_LOGIN_SUCCESS).isEmpty(),
                "密码错误不得写登录成功审计");
        assertEquals(1, audits(AuthService.ACTION_LOGIN_FAILED).size());
        assertNull(audits(AuthService.ACTION_LOGIN_FAILED).get(0).userId());
    }

    @Test
    void s01_3_logoutInvalidatesToken() throws Exception {
        String token = HttpTestSupport.loginOk(port(), "2026001", AuthTestSupport.PASSWORD).token();

        HttpResponse<String> logout = HttpTestSupport.post(port(), ApiPaths.LOGOUT, token, null);
        assertEquals(200, logout.statusCode());

        HttpResponse<String> session = HttpTestSupport.get(port(), ApiPaths.SESSION, token);
        assertEquals(401, session.statusCode());
        assertEquals("AUTH_UNAUTHORIZED",
                Json.read(session.body(), ErrorResponse.class).code());
        assertEquals(0, context.sessions().size());
        assertEquals(1, audits(AuthService.ACTION_LOGOUT).size());
    }

    @Test
    void s01_4_sessionEndpointRestoresProfile() throws Exception {
        LoginResponse login = HttpTestSupport.loginOk(port(), "2026001", AuthTestSupport.PASSWORD);

        HttpResponse<String> response = HttpTestSupport.get(port(), ApiPaths.SESSION, login.token());

        assertEquals(200, response.statusCode());
        SessionResponse session = Json.read(response.body(), SessionResponse.class);
        assertEquals("2026001", session.user().account());
        assertEquals("计科2401", session.user().className());
        assertEquals(login.expiresAt(), session.expiresAt());
    }

    @Test
    void s01_5_loginAuditHasNoPasswordOrToken() throws Exception {
        LoginResponse login = HttpTestSupport.loginOk(port(), "2026001", AuthTestSupport.PASSWORD);

        List<AuditLog> records = audits(AuthService.ACTION_LOGIN_SUCCESS);
        assertEquals(1, records.size());
        AuditLog record = records.get(0);
        assertEquals(student.id(), record.userId());
        assertNotNull(record.sourceAddress());
        assertFalse(record.detail() == null && record.sourceAddress() == null);
        String serialized = String.valueOf(record.detail());
        assertFalse(serialized.contains(AuthTestSupport.PASSWORD), "审计不得含明文密码");
        assertFalse(serialized.contains(login.token()), "审计不得含会话令牌");
    }

    @Test
    void s01_6_disabledAccountIsRejected() throws Exception {
        AuthTestSupport.createUser(provider, "2026002", Role.STUDENT, "计科2401", false);

        HttpResponse<String> response = login("2026002", AuthTestSupport.PASSWORD);

        assertEquals(401, response.statusCode());
        assertEquals("ACCOUNT_DISABLED", Json.read(response.body(), ErrorResponse.class).code());
        assertEquals(0, context.sessions().size());
    }

    @Test
    void s01_7_unknownAccountUsesSameErrorCodeAsWrongPassword() throws Exception {
        HttpResponse<String> response = login("2999999", AuthTestSupport.PASSWORD);

        assertEquals(401, response.statusCode());
        assertEquals("AUTH_BAD_CREDENTIALS", Json.read(response.body(), ErrorResponse.class).code());
    }

    @Test
    void s01_8_twoLoginsCreateIndependentSessions() throws Exception {
        LoginResponse first = HttpTestSupport.loginOk(port(), "2026001", AuthTestSupport.PASSWORD);
        LoginResponse second = HttpTestSupport.loginOk(port(), "2026001", AuthTestSupport.PASSWORD);

        assertNotEquals(first.token(), second.token());
        assertEquals(2, context.sessions().size());
        assertEquals(200, HttpTestSupport.get(port(), ApiPaths.SESSION, first.token()).statusCode());
        assertEquals(200, HttpTestSupport.get(port(), ApiPaths.SESSION, second.token()).statusCode());
    }

    private HttpResponse<String> login(String account, String password) throws Exception {
        return HttpTestSupport.post(port(), ApiPaths.LOGIN, null,
                new LoginRequest(account, password));
    }

    private List<AuditLog> audits(String action) {
        return context.adminDao().findAuditByAction(action, Instant.EPOCH,
                Instant.now().plusSeconds(60), 20);
    }

    private int port() {
        return server.port();
    }

    private ApiServer startServer() {
        try {
            return ApiServer.start(0, context);
        } catch (Exception e) {
            throw new IllegalStateException("启动测试服务端失败", e);
        }
    }
}
