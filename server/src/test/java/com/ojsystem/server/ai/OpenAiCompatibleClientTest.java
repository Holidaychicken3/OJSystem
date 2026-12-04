package com.ojsystem.server.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.json.Json;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** S7 §5.1：OpenAI 兼容客户端请求构造、鉴权头、重试与超时。 */
class OpenAiCompatibleClientTest {

    private HttpServer server;
    private final AtomicReference<String> requestBody = new AtomicReference<>();
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicInteger calls = new AtomicInteger();
    private volatile int responseStatus = 200;
    private volatile long responseDelayMs;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/chat/completions", exchange -> {
            calls.incrementAndGet();
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8));
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            if (responseDelayMs > 0) {
                try {
                    Thread.sleep(responseDelayMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            String response = responseStatus == 200
                    ? "{\"choices\":[{\"message\":{\"content\":\"分析文本\"}}]}"
                    : "{\"error\":\"bad\"}";
            byte[] bytes = response.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(responseStatus, bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void sendsRequestAndParsesContent() {
        AiConfig config = config("key-1", Duration.ofSeconds(5), 1);
        AnalysisCompletion completion = new OpenAiCompatibleClient(config).complete(request());

        assertEquals("分析文本", completion.rawText());
        assertEquals("test-model", completion.modelId());
        assertEquals("Bearer key-1", authorization.get());
        assertTrue(requestBody.get().contains("\"model\":\"test-model\""));
        assertTrue(requestBody.get().contains("\"messages\""));
        assertTrue(requestBody.get().contains("\"temperature\":0.2"));
        assertTrue(requestBody.get().contains("\"max_tokens\":1200"));
    }

    @Test
    void omitsAuthorizationWhenKeyIsBlank() {
        new OpenAiCompatibleClient(config("", Duration.ofSeconds(5), 1)).complete(request());
        assertNull(authorization.get());
    }

    @Test
    void retriesFiveHundredOnce() {
        responseStatus = 500;
        AiCallException error = assertThrows(AiCallException.class,
                () -> new OpenAiCompatibleClient(config("", Duration.ofSeconds(5), 1))
                        .complete(request()));

        assertEquals("AI_UNAVAILABLE", error.errorCode());
        assertEquals(2, calls.get());
    }

    @Test
    void doesNotRetryClientError() {
        responseStatus = 400;
        assertThrows(AiCallException.class,
                () -> new OpenAiCompatibleClient(config("", Duration.ofSeconds(5), 1))
                        .complete(request()));
        assertEquals(1, calls.get());
    }

    @Test
    void mapsTimeoutWithoutRetry() {
        responseDelayMs = 1_000;
        AiCallException error = assertThrows(AiCallException.class,
                () -> new OpenAiCompatibleClient(config("", Duration.ofMillis(150), 1))
                        .complete(request()));

        assertEquals("AI_TIMEOUT", error.errorCode());
        assertEquals(1, calls.get());
    }

    @Test
    void rejectsWhenNotConfigured() {
        AiConfig config = new AiConfig(true, "", "", "", Duration.ofSeconds(1), 0, 1,
                60_000, 50);
        AiCallException error = assertThrows(AiCallException.class,
                () -> new OpenAiCompatibleClient(config).complete(request()));
        assertEquals("AI_NOT_CONFIGURED", error.errorCode());
    }

    private AiConfig config(String key, Duration timeout, int retries) {
        return new AiConfig(true, "http://localhost:" + server.getAddress().getPort(), key,
                "test-model", timeout, retries, 1, 60_000, 50);
    }

    private static AnalysisRequest request() {
        return new AnalysisRequest(7L, 1L, "system", "user");
    }
}
