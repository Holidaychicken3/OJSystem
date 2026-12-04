package com.ojsystem.server.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ojsystem.common.json.Json;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * OpenAI 兼容的 {@code /chat/completions} 客户端（非流式）。
 *
 * <p>5xx / 连接失败按配置重试；4xx 与超时不重试。日志只记录提交/题目编号、错误码、
 * 耗时与模型名，不记录提示词、代码或 API Key（FR-A-06.4、NFR-SEC-06）。</p>
 */
public final class OpenAiCompatibleClient implements AiModelClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAiCompatibleClient.class);
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(10);

    private final AiConfig config;
    private final HttpClient httpClient;

    public OpenAiCompatibleClient(AiConfig config) {
        this(config, HttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT)
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build());
    }

    public OpenAiCompatibleClient(AiConfig config, HttpClient httpClient) {
        this.config = config;
        this.httpClient = httpClient;
    }

    @Override
    public AnalysisCompletion complete(AnalysisRequest request) {
        if (!config.configured()) {
            throw new AiCallException("AI_NOT_CONFIGURED", "AI 分析未配置");
        }
        long startNanos = System.nanoTime();
        String body = requestBody(request);
        int attempts = Math.max(0, config.maxRetries()) + 1;
        RuntimeException lastFailure = null;
        for (int attempt = 0; attempt < attempts; attempt++) {
            try {
                HttpResponse<String> response = send(body);
                int status = response.statusCode();
                if (status >= 200 && status < 300) {
                    String content;
                    try {
                        content = extractContent(response.body());
                    } catch (AiCallException e) {
                        lastFailure = e;
                        if (attempt < attempts - 1) {
                            log.warn("AI completion empty/invalid, retrying | submissionId={}"
                                            + " | reason={}",
                                    request.submissionId(), e.getMessage());
                            continue;
                        }
                        throw e;
                    }
                    long elapsed = elapsedMillis(startNanos);
                    log.info("AI completion ok | submissionId={} | problemId={} | modelId={}"
                                    + " | elapsedMs={}",
                            request.submissionId(), request.problemId(), config.model(), elapsed);
                    return new AnalysisCompletion(content, config.model(), elapsed);
                }
                if (status == 401 || status == 403) {
                    throw new AiCallException("AI_NOT_CONFIGURED", "模型鉴权失败（HTTP " + status + "）");
                }
                if (status >= 500) {
                    lastFailure = new AiCallException("AI_UNAVAILABLE",
                            "模型服务不可用（HTTP " + status + "）");
                    if (attempt < attempts - 1) {
                        log.warn("AI completion 5xx, retrying | submissionId={} | status={}",
                                request.submissionId(), status);
                        continue;
                    }
                    break;
                }
                throw new AiCallException("AI_UNAVAILABLE", "模型请求失败（HTTP " + status + "）");
            } catch (HttpTimeoutException e) {
                throw new AiCallException("AI_TIMEOUT", "模型调用超时", e);
            } catch (IOException e) {
                lastFailure = new AiCallException("AI_UNAVAILABLE", "模型连接失败", e);
                if (attempt < attempts - 1) {
                    log.warn("AI completion IO failure, retrying | submissionId={} | error={}",
                            request.submissionId(), e.getClass().getSimpleName());
                    continue;
                }
                break;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new AiCallException("AI_UNAVAILABLE", "模型调用被中断", e);
            }
        }
        long elapsed = elapsedMillis(startNanos);
        String errorCode = lastFailure instanceof AiCallException call
                ? call.errorCode() : "AI_UNAVAILABLE";
        log.warn("AI completion failed | submissionId={} | problemId={} | errorCode={} | elapsedMs={}",
                request.submissionId(), request.problemId(), errorCode, elapsed);
        if (lastFailure instanceof AiCallException call) {
            throw call;
        }
        throw new AiCallException("AI_UNAVAILABLE", "模型调用失败");
    }

    private HttpResponse<String> send(String body) throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(config.chatCompletionsUrl()))
                .timeout(config.timeout())
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        if (!config.apiKey().isBlank()) {
            builder.header("Authorization", "Bearer " + config.apiKey());
        }
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private String requestBody(AnalysisRequest request) {
        ObjectNode root = Json.mapper().createObjectNode();
        root.put("model", config.model());
        root.put("temperature", 0.2);
        root.put("max_tokens", 2000);
        root.put("stream", false);
        ArrayNode messages = root.putArray("messages");
        messages.addObject().put("role", "system").put("content", request.systemPrompt());
        messages.addObject().put("role", "user").put("content", request.userPrompt());
        return Json.write(root);
    }

    private static String extractContent(String body) {
        try {
            JsonNode root = Json.mapper().readTree(body);
            JsonNode content = root.path("choices").path(0).path("message").path("content");
            if (content.isMissingNode() || content.isNull() || content.asText().isBlank()) {
                throw new AiCallException("AI_UNAVAILABLE", "模型返回内容为空");
            }
            return content.asText();
        } catch (AiCallException e) {
            throw e;
        } catch (Exception e) {
            throw new AiCallException("AI_UNAVAILABLE", "模型响应格式不正确", e);
        }
    }

    private static long elapsedMillis(long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }
}
