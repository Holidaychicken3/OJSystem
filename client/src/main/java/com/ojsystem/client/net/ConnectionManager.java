package com.ojsystem.client.net;

import com.ojsystem.common.AppInfo;
import com.ojsystem.common.api.ApiPaths;
import com.ojsystem.common.protocol.ServerEvent;
import com.ojsystem.common.protocol.SseParser;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * SSE 连接管理：断线自动重连、心跳活动检测、按序号去重、Last-Event-ID 补发。
 *
 * <p>状态三态 {@link Status#CONNECTING}/{@link Status#CONNECTED}/{@link Status#DISCONNECTED}
 * 对应界面“连接中/已连接/已断开”（FR-C-02.2）。回调均在工作线程触发，
 * 界面层需自行切回 UI 线程。</p>
 */
public final class ConnectionManager {

    public enum Status {
        CONNECTING,
        CONNECTED,
        DISCONNECTED
    }

    public interface Listener {
        void onStatus(Status status, String detail);

        void onEvent(ServerEvent event);

        void onSessionExpired();
    }

    private static final Duration RECONNECT_MAX_DELAY = Duration.ofSeconds(5);
    private static final int FAILURES_BEFORE_HINT = 3;

    private final String baseUrl;
    private final Listener listener;
    private final Duration staleTimeout;
    private final HttpClient http;
    private final AtomicLong lastActivity = new AtomicLong();

    private volatile boolean running;
    private volatile boolean sessionExpired;
    private volatile InputStream activeBody;
    private volatile Thread worker;
    private volatile ScheduledExecutorService watchdog;
    private volatile String token;
    private volatile long lastEventId;

    public ConnectionManager(String baseUrl, Listener listener) {
        this(baseUrl, listener, Duration.ofSeconds(25));
    }

    public ConnectionManager(String baseUrl, Listener listener, Duration staleTimeout) {
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.listener = listener;
        this.staleTimeout = staleTimeout;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    public synchronized void start(String token, long initialLastEventId) {
        stop();
        this.token = token;
        this.lastEventId = Math.max(0, initialLastEventId);
        this.sessionExpired = false;
        this.running = true;
        lastActivity.set(System.currentTimeMillis());

        Thread thread = new Thread(this::runLoop, "oj-sse-client");
        thread.setDaemon(true);
        this.worker = thread;
        thread.start();

        ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread watchdogThread = new Thread(runnable, "oj-sse-watchdog");
            watchdogThread.setDaemon(true);
            return watchdogThread;
        });
        this.watchdog = scheduler;
        scheduler.scheduleWithFixedDelay(this::checkStale, 2, 2, TimeUnit.SECONDS);
    }

    /** 立即重试（跳过退避等待）。 */
    public void reconnectNow() {
        Thread thread = worker;
        if (running && thread != null) {
            thread.interrupt();
        }
    }

    public synchronized void stop() {
        running = false;
        closeActiveBody();
        Thread thread = worker;
        if (thread != null) {
            thread.interrupt();
            worker = null;
        }
        ScheduledExecutorService scheduler = watchdog;
        if (scheduler != null) {
            scheduler.shutdownNow();
            watchdog = null;
        }
    }

    public long lastEventId() {
        return lastEventId;
    }

    private void runLoop() {
        int failures = 0;
        while (running) {
            notifyStatus(Status.CONNECTING, "正在连接服务端");
            try {
                connectOnce();
                failures = 0;
                if (!running || sessionExpired) {
                    break;
                }
                notifyStatus(Status.DISCONNECTED, "连接已断开，正在重连");
            } catch (SessionExpiredException e) {
                sessionExpired = true;
                break;
            } catch (IOException e) {
                if (!running || sessionExpired) {
                    break;
                }
                failures++;
                notifyStatus(Status.DISCONNECTED,
                        failures >= FAILURES_BEFORE_HINT ? "无法连接服务端" : "连接失败，正在重试");
            } catch (InterruptedException e) {
                if (!running || sessionExpired) {
                    break;
                }
            }

            if (!running || sessionExpired) {
                break;
            }
            long delayMillis = Math.min(RECONNECT_MAX_DELAY.toMillis(),
                    1000L * Math.max(1, failures));
            try {
                Thread.sleep(delayMillis);
            } catch (InterruptedException e) {
                if (!running) {
                    break;
                }
            }
        }
        if (sessionExpired) {
            listener.onSessionExpired();
        }
    }

    private void connectOnce() throws IOException, InterruptedException, SessionExpiredException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + ApiPaths.EVENTS))
                .timeout(Duration.ofSeconds(10))
                .header("Accept", "text/event-stream")
                .header("Authorization", "Bearer " + token)
                .header("X-OJS-Client-Version", AppInfo.VERSION)
                .GET();
        if (lastEventId > 0) {
            builder.header("Last-Event-ID", Long.toString(lastEventId));
        }

        HttpResponse<InputStream> response =
                http.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
        if (response.statusCode() == 401) {
            closeQuietly(response.body());
            throw new SessionExpiredException();
        }
        if (response.statusCode() != 200) {
            closeQuietly(response.body());
            throw new IOException("SSE HTTP " + response.statusCode());
        }

        lastActivity.set(System.currentTimeMillis());
        try (InputStream body = response.body()) {
            activeBody = body;
            notifyStatus(Status.CONNECTED, "已连接");
            BufferedReader reader =
                    new BufferedReader(new InputStreamReader(body, StandardCharsets.UTF_8));
            SseParser parser = new SseParser();
            String line;
            while (running && !sessionExpired && (line = reader.readLine()) != null) {
                lastActivity.set(System.currentTimeMillis());
                parser.feed(line).ifPresent(this::deliver);
            }
        } finally {
            activeBody = null;
        }
    }

    private void deliver(ServerEvent event) {
        if (event.id() > 0) {
            if (event.id() <= lastEventId) {
                return;
            }
            lastEventId = event.id();
        }
        if (ServerEvent.HEARTBEAT.equals(event.type())) {
            return;
        }
        if (ServerEvent.SESSION_EXPIRED.equals(event.type())) {
            sessionExpired = true;
            closeActiveBody();
            return;
        }
        listener.onEvent(event);
    }

    private void checkStale() {
        if (!running) {
            return;
        }
        InputStream body = activeBody;
        if (body != null
                && System.currentTimeMillis() - lastActivity.get() > staleTimeout.toMillis()) {
            closeActiveBody();
        }
    }

    private void closeActiveBody() {
        InputStream body = activeBody;
        if (body != null) {
            closeQuietly(body);
        }
    }

    private static void closeQuietly(InputStream stream) {
        try {
            stream.close();
        } catch (IOException ignored) {
            // 关闭失败不影响重连
        }
    }

    private void notifyStatus(Status status, String detail) {
        try {
            listener.onStatus(status, detail);
        } catch (RuntimeException ignored) {
            // 界面回调异常不得中断连接线程
        }
    }

    private static final class SessionExpiredException extends Exception {
        private static final long serialVersionUID = 1L;
    }
}
