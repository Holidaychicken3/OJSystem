package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.ApiPaths;
import com.ojsystem.common.api.ErrorResponse;
import com.ojsystem.common.api.LoginResponse;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.model.Role;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.ServerContext;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.testing.AuthTestSupport;
import com.ojsystem.server.testing.HttpTestSupport;
import com.ojsystem.server.testing.SseTestClient;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** FR-C-02 连接管理：SSE 鉴权、内容类型与多会话隔离。 */
class FR_C_02_ConnectionIT {

    private ServerContext context;
    private ApiServer server;

    @BeforeAll
    static void prepareDatabase() {
        TestDatabase.prepare();
    }

    @BeforeEach
    void setUp() {
        TestDatabase.clearData();
        ConnectionProvider provider = TestDatabase.provider();
        AuthTestSupport.createUser(provider, "2026001", Role.STUDENT, "计科2401", true);
        context = AuthTestSupport.context(provider);
        try {
            server = ApiServer.start(0, context);
        } catch (Exception e) {
            throw new IllegalStateException("启动测试服务端失败", e);
        }
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    void c02_1_sseWithTokenReturnsEventStream() throws Exception {
        String token = HttpTestSupport.loginOk(port(), "2026001", AuthTestSupport.PASSWORD).token();

        try (SseTestClient client = SseTestClient.connect(port(), token, 0)) {
            assertEquals(200, client.statusCode());
            assertTrue(client.contentType().startsWith("text/event-stream"),
                    "实际 Content-Type：" + client.contentType());
        }
    }

    @Test
    void c02_2_sseWithoutTokenReturns401() throws Exception {
        try (SseTestClient client = SseTestClient.connect(port(), null, 0)) {
            assertEquals(401, client.statusCode());
            assertEquals("AUTH_UNAUTHORIZED",
                    Json.read(client.errorBody(), ErrorResponse.class).code());
        }
    }

    @Test
    void c02_3_sseWithInvalidTokenReturns401() throws Exception {
        try (SseTestClient client = SseTestClient.connect(port(), "not-a-token", 0)) {
            assertEquals(401, client.statusCode());
        }
    }

    @Test
    void c02_4_sessionWithInvalidTokenReturns401() throws Exception {
        HttpResponse<String> response =
                HttpTestSupport.get(port(), ApiPaths.SESSION, "not-a-token");

        assertEquals(401, response.statusCode());
        assertEquals("AUTH_UNAUTHORIZED", Json.read(response.body(), ErrorResponse.class).code());
    }

    @Test
    void c02_5_twoClientsKeepIndependentSessions() throws Exception {
        LoginResponse first = HttpTestSupport.loginOk(port(), "2026001", AuthTestSupport.PASSWORD);
        LoginResponse second = HttpTestSupport.loginOk(port(), "2026001", AuthTestSupport.PASSWORD);
        assertNotEquals(first.token(), second.token());

        HttpTestSupport.post(port(), ApiPaths.LOGOUT, first.token(), null);

        assertEquals(401,
                HttpTestSupport.get(port(), ApiPaths.SESSION, first.token()).statusCode());
        assertEquals(200,
                HttpTestSupport.get(port(), ApiPaths.SESSION, second.token()).statusCode());
    }

    @Test
    void c02_6_methodNotAllowedReturns405() throws Exception {
        HttpResponse<String> response = HttpTestSupport.get(port(), ApiPaths.LOGIN, null);

        assertEquals(405, response.statusCode());
        assertEquals("METHOD_NOT_ALLOWED", Json.read(response.body(), ErrorResponse.class).code());
    }

    private int port() {
        return server.port();
    }
}
