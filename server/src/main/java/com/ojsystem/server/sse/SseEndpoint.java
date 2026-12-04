package com.ojsystem.server.sse;

import com.ojsystem.common.api.ErrorCode;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.protocol.ServerEvent;
import com.ojsystem.server.auth.Session;
import com.ojsystem.server.auth.SessionStore;
import com.ojsystem.server.http.HttpUtil;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * SSE 长连接入口。
 *
 * <p>鉴权使用 {@code Authorization: Bearer}；事件帧包含 {@code id}/{@code event}/{@code data}。
 * 心跳事件不带 id，避免推进客户端的 Last-Event-ID 导致数据事件漏补。</p>
 */
public final class SseEndpoint {

    private static final Logger log = LoggerFactory.getLogger(SseEndpoint.class);

    private final SessionStore sessions;
    private final EventHub eventHub;
    private final Duration heartbeatInterval;
    private final Clock clock;

    public SseEndpoint(SessionStore sessions, EventHub eventHub, Duration heartbeatInterval,
                       Clock clock) {
        this.sessions = sessions;
        this.eventHub = eventHub;
        this.heartbeatInterval = heartbeatInterval;
        this.clock = clock;
    }

    public void handle(HttpExchange exchange) {
        String token = HttpUtil.bearerToken(exchange);
        Session session = token == null ? null : sessions.find(token).orElse(null);
        if (session == null) {
            HttpUtil.writeError(exchange, ErrorCode.AUTH_UNAUTHORIZED);
            return;
        }

        long lastEventId = parseLastEventId(HttpUtil.header(exchange, "Last-Event-ID"));
        exchange.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        exchange.getResponseHeaders().set("Cache-Control", "no-cache");
        exchange.getResponseHeaders().set("Connection", "keep-alive");
        exchange.getResponseHeaders().set("X-Accel-Buffering", "no");
        try {
            exchange.sendResponseHeaders(200, 0);
        } catch (IOException e) {
            log.debug("SSE handshake failed | userId={}", session.userId());
            return;
        }

        EventHub.Subscription subscription = eventHub.subscribe(session, lastEventId);
        try (OutputStream out = exchange.getResponseBody()) {
            while (!subscription.isClosed()) {
                if (sessions.find(token).isEmpty()) {
                    write(out, ServerEvent.control(ServerEvent.SESSION_EXPIRED, clock.millis(), Map.of()));
                    break;
                }
                ServerEvent event = subscription.poll(heartbeatInterval.toMillis());
                if (event == null) {
                    write(out, ServerEvent.heartbeat(clock.millis()));
                } else if (EventHub.Subscription.CLOSED_TYPE.equals(event.type())) {
                    break;
                } else {
                    write(out, event);
                }
            }
        } catch (IOException e) {
            log.debug("SSE connection closed | userId={}", session.userId());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            eventHub.unsubscribe(subscription);
            log.debug("SSE connection ended | userId={}", session.userId());
        }
    }

    private static void write(OutputStream out, ServerEvent event) throws IOException {
        StringBuilder frame = new StringBuilder(128);
        if (event.hasId()) {
            frame.append("id: ").append(event.id()).append('\n');
        }
        frame.append("event: ").append(event.type()).append('\n');
        frame.append("data: ").append(Json.write(event)).append("\n\n");
        out.write(frame.toString().getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    private static long parseLastEventId(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        try {
            return Math.max(0, Long.parseLong(raw.trim()));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
