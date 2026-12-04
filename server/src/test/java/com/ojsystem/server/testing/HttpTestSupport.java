package com.ojsystem.server.testing;

import com.ojsystem.common.api.LoginResponse;
import com.ojsystem.common.json.Json;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** 测试用 HTTP 调用。 */
public final class HttpTestSupport {

    private static final HttpClient HTTP = HttpClient.newHttpClient();
    private static final Duration TIMEOUT = Duration.ofSeconds(120);

    public static HttpResponse<String> post(int port, String path, String token, Object body)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder = base(port, path).timeout(TIMEOUT);
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (body == null) {
            builder.POST(HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(Json.write(body),
                            StandardCharsets.UTF_8));
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    public static HttpResponse<String> get(int port, String path, String token)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder = base(port, path).timeout(TIMEOUT).GET();
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    public static HttpResponse<String> put(int port, String path, String token, Object body)
            throws IOException, InterruptedException {
        HttpRequest.Builder builder = base(port, path).timeout(TIMEOUT);
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        builder.header("Content-Type", "application/json; charset=utf-8")
                .PUT(HttpRequest.BodyPublishers.ofString(Json.write(body),
                        StandardCharsets.UTF_8));
        return HTTP.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    public static LoginResponse loginOk(int port, String account, String password)
            throws IOException, InterruptedException {
        HttpResponse<String> response = post(port, "/api/auth/login", null,
                new com.ojsystem.common.api.LoginRequest(account, password));
        if (response.statusCode() != 200) {
            throw new IllegalStateException("登录失败：" + response.statusCode() + " " + response.body());
        }
        return Json.read(response.body(), LoginResponse.class);
    }

    private static HttpRequest.Builder base(int port, String path) {
        return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Accept", "application/json");
    }

    private HttpTestSupport() {
    }
}
