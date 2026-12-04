package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.User;
import com.ojsystem.common.protocol.ServerEvent;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.ServerContext;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.testing.AuthTestSupport;
import com.ojsystem.server.testing.HttpTestSupport;
import com.ojsystem.server.testing.SseTestClient;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** FR-C-03 心跳与重连：心跳到达、事件推送与 Last-Event-ID 补发。 */
class FR_C_03_HeartbeatIT {

    private static final Duration EVENT_TIMEOUT = Duration.ofSeconds(5);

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
        student = AuthTestSupport.createUser(provider, "2026001", Role.STUDENT, "计科2401", true);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    void c03_1_heartbeatIsSentWithinConfiguredInterval() throws Exception {
        startServer(Duration.ofMillis(150), 100);
        String token = login();

        try (SseTestClient client = SseTestClient.connect(port(), token, 0)) {
            assertEquals(200, client.statusCode());
            ServerEvent heartbeat = awaitType(client, ServerEvent.HEARTBEAT, EVENT_TIMEOUT);
            assertNotNull(heartbeat, "应在心跳间隔内收到 HEARTBEAT 事件");
            assertTrue(heartbeat.id() == 0, "心跳不得带序号");
        }
    }

    @Test
    void c03_2_reconnectWithLastEventIdReplaysMissedEvent() throws Exception {
        startServer(Duration.ofSeconds(10), 100);
        String token = login();

        ServerEvent received;
        try (SseTestClient first = SseTestClient.connect(port(), token, 0)) {
            assertEquals(200, first.statusCode());
            ServerEvent published = context.eventHub().publish(student.id(),
                    ServerEvent.SYSTEM_NOTICE, Map.of("seq", 1));
            received = awaitId(first, published.id(), EVENT_TIMEOUT);
            assertNotNull(received, "连接期间应收到推送事件");
            assertEquals(published.id(), received.id());
        }

        ServerEvent missed = context.eventHub().publish(student.id(),
                ServerEvent.SYSTEM_NOTICE, Map.of("seq", 2));

        try (SseTestClient second = SseTestClient.connect(port(), token, received.id())) {
            ServerEvent replayed = awaitId(second, missed.id(), EVENT_TIMEOUT);
            assertNotNull(replayed, "重连后应按 Last-Event-ID 补发缺口事件");
            assertEquals(missed.id(), replayed.id());
        }
    }

    @Test
    void c03_3_gapBeyondHistoryRequestsResync() throws Exception {
        startServer(Duration.ofSeconds(10), 2);
        String token = login();

        ServerEvent first = context.eventHub().publish(student.id(),
                ServerEvent.SYSTEM_NOTICE, Map.of("seq", 1));
        context.eventHub().publish(student.id(), ServerEvent.SYSTEM_NOTICE, Map.of("seq", 2));
        context.eventHub().publish(student.id(), ServerEvent.SYSTEM_NOTICE, Map.of("seq", 3));
        context.eventHub().publish(student.id(), ServerEvent.SYSTEM_NOTICE, Map.of("seq", 4));

        try (SseTestClient client = SseTestClient.connect(port(), token, first.id())) {
            ServerEvent resync = awaitType(client, ServerEvent.RESYNC_REQUIRED, EVENT_TIMEOUT);
            assertNotNull(resync, "缺口超出保留窗口时应下发 RESYNC_REQUIRED");
        }
    }

    private void startServer(Duration heartbeat, int historyCapacity) {
        if (server != null) {
            server.stop();
        }
        context = AuthTestSupport.context(provider, heartbeat, historyCapacity);
        try {
            server = ApiServer.start(0, context);
        } catch (Exception e) {
            throw new IllegalStateException("启动测试服务端失败", e);
        }
    }

    private String login() throws Exception {
        return HttpTestSupport.loginOk(port(), "2026001", AuthTestSupport.PASSWORD).token();
    }

    private int port() {
        return server.port();
    }

    private static ServerEvent awaitType(SseTestClient client, String type, Duration timeout)
            throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            ServerEvent event = client.poll(Duration.ofMillis(200));
            if (event != null && type.equals(event.type())) {
                return event;
            }
        }
        return null;
    }

    private static ServerEvent awaitId(SseTestClient client, long id, Duration timeout)
            throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            ServerEvent event = client.poll(Duration.ofMillis(200));
            if (event != null && event.id() == id) {
                return event;
            }
        }
        return null;
    }
}
