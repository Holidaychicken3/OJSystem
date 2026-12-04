package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import com.ojsystem.common.api.ApiPaths;
import com.ojsystem.common.api.ErrorResponse;
import com.ojsystem.common.api.LoginRequest;
import com.ojsystem.common.json.Json;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.ServerContext;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.testing.AuthTestSupport;
import com.ojsystem.server.testing.HttpTestSupport;
import java.net.http.HttpResponse;
import java.sql.SQLException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** FR-S-12 服务不可用提示：数据库不可用时必须返回 503，而不是凭据错误。 */
class FR_S_12_ServiceUnavailableIT {

    private ApiServer server;

    @BeforeAll
    static void prepareDatabase() {
        TestDatabase.prepare();
    }

    @BeforeEach
    void setUp() {
        ConnectionProvider failingProvider = () -> {
            throw new SQLException("connection refused");
        };
        ServerContext context = AuthTestSupport.context(failingProvider);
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
    void s12_1_loginReturnsServiceUnavailableWhenDatabaseIsDown() throws Exception {
        HttpResponse<String> response = HttpTestSupport.post(server.port(), ApiPaths.LOGIN, null,
                new LoginRequest("2026001", "whatever"));

        assertEquals(503, response.statusCode());
        assertEquals("SERVICE_UNAVAILABLE", Json.read(response.body(), ErrorResponse.class).code());
    }

    @Test
    void s12_2_healthStaysAvailableWhenDatabaseIsDown() throws Exception {
        HttpResponse<String> response =
                HttpTestSupport.get(server.port(), ApiPaths.HEALTH, null);

        assertEquals(200, response.statusCode());
    }

    @Test
    void s12_3_unavailableIsNotReportedAsBadCredentials() throws Exception {
        HttpResponse<String> response = HttpTestSupport.post(server.port(), ApiPaths.LOGIN, null,
                new LoginRequest("2026001", "whatever"));

        ErrorResponse error = Json.read(response.body(), ErrorResponse.class);
        assertNotEquals("AUTH_BAD_CREDENTIALS", error.code());
        assertNotEquals("ACCOUNT_DISABLED", error.code());
    }
}
