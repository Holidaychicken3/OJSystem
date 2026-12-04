package com.ojsystem.server.testing;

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
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * 测试用 SSE 客户端：后台线程读流并解析事件，测试通过队列带超时取事件。
 */
public final class SseTestClient implements AutoCloseable {

    private final HttpResponse<InputStream> response;
    private final InputStream body;
    private final BlockingQueue<ServerEvent> events = new LinkedBlockingQueue<>();
    private final Thread reader;

    public static SseTestClient connect(int port, String token, long lastEventId)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder =
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + ApiPaths.EVENTS))
                        .timeout(Duration.ofSeconds(5))
                        .header("Accept", "text/event-stream")
                        .GET();
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (lastEventId > 0) {
            builder.header("Last-Event-ID", Long.toString(lastEventId));
        }
        HttpResponse<InputStream> response = HttpClient.newHttpClient()
                .send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
        return new SseTestClient(response);
    }

    private SseTestClient(HttpResponse<InputStream> response) {
        this.response = response;
        this.body = response.body();
        if (response.statusCode() == 200) {
            this.reader = new Thread(this::readLoop, "sse-test-reader");
            this.reader.setDaemon(true);
            this.reader.start();
        } else {
            this.reader = null;
        }
    }

    public int statusCode() {
        return response.statusCode();
    }

    public String contentType() {
        return response.headers().firstValue("Content-Type").orElse("");
    }

    public String errorBody() throws IOException {
        return new String(body.readAllBytes(), StandardCharsets.UTF_8);
    }

    public ServerEvent poll(Duration timeout) throws InterruptedException {
        return events.poll(timeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    private void readLoop() {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(body, StandardCharsets.UTF_8))) {
            SseParser parser = new SseParser();
            String line;
            while ((line = reader.readLine()) != null) {
                parser.feed(line).ifPresent(events::offer);
            }
        } catch (IOException ignored) {
            // 关闭连接时的正常异常
        }
    }

    @Override
    public void close() {
        try {
            body.close();
        } catch (IOException ignored) {
            // 忽略
        }
        if (reader != null) {
            reader.interrupt();
        }
    }
}
