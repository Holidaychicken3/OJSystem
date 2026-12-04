package com.ojsystem.client.net;

import com.ojsystem.common.AppInfo;
import com.ojsystem.common.HealthStatus;
import com.ojsystem.common.api.ApiPaths;
import com.ojsystem.common.api.ErrorResponse;
import com.ojsystem.common.api.LoginRequest;
import com.ojsystem.common.api.LoginResponse;
import com.ojsystem.common.api.RegisterRequest;
import com.ojsystem.common.api.SessionResponse;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.json.JsonException;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * 服务端 REST 客户端。所有请求带客户端版本标识（NFR-COMP-03.1），
 * 连接失败与 5xx 统一映射为“服务不可用”，不与凭据错误混用。
 */
public final class ServerClient {

    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

    private final String baseUrl;
    private final HttpClient http;

    public ServerClient(String baseUrl) {
        String normalized = baseUrl == null || baseUrl.isBlank()
                ? "http://localhost:8080"
                : baseUrl.trim();
        this.baseUrl = normalized.endsWith("/")
                ? normalized.substring(0, normalized.length() - 1)
                : normalized;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    /** 地址优先级：系统属性 ojsystem.server.url > 环境变量 OJS_SERVER_URL > 本机 8080。 */
    public static ServerClient fromEnvironment() {
        String property = System.getProperty("ojsystem.server.url");
        if (property != null && !property.isBlank()) {
            return new ServerClient(property);
        }
        String env = System.getenv("OJS_SERVER_URL");
        return new ServerClient(env == null || env.isBlank() ? "http://localhost:8080" : env);
    }

    public String baseUrl() {
        return baseUrl;
    }

    public HealthStatus health() throws ClientException {
        return request("GET", ApiPaths.HEALTH, null, null, HealthStatus.class);
    }

    public LoginResponse login(String account, String password) throws ClientException {
        return request("POST", ApiPaths.LOGIN, null, new LoginRequest(account, password),
                LoginResponse.class);
    }

    public LoginResponse register(String role, String account, String className, String password)
            throws ClientException {
        return request("POST", ApiPaths.REGISTER, null,
                new RegisterRequest(role, account, className, password), LoginResponse.class);
    }

    public SessionResponse session(String token) throws ClientException {
        return request("GET", ApiPaths.SESSION, token, null, SessionResponse.class);
    }

    public void logout(String token) throws ClientException {
        request("POST", ApiPaths.LOGOUT, token, null, Void.class);
    }

    private <T> T request(String method, String path, String token, Object body, Class<T> type)
            throws ClientException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(REQUEST_TIMEOUT)
                .header("Accept", "application/json")
                .header("X-OJS-Client-Version", AppInfo.VERSION);
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", "application/json; charset=utf-8")
                    .method(method, HttpRequest.BodyPublishers.ofString(Json.write(body),
                            StandardCharsets.UTF_8));
        }

        HttpResponse<String> response;
        try {
            response = http.send(builder.build(),
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw ClientException.unavailable("无法连接服务端", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw ClientException.unavailable("请求被中断", e);
        }

        int status = response.statusCode();
        if (status >= 200 && status < 300) {
            if (type == Void.class) {
                return null;
            }
            try {
                return Json.read(response.body(), type);
            } catch (JsonException e) {
                throw new ClientException(ClientException.Kind.PROTOCOL, status, "",
                        "响应格式不正确");
            }
        }

        ErrorResponse error = parseError(response.body());
        throw new ClientException(kindOf(status, error.code()), status, error.code(),
                error.message());
    }

    private static ErrorResponse parseError(String body) {
        try {
            ErrorResponse error = Json.read(body, ErrorResponse.class);
            return error.code() == null ? new ErrorResponse("", "服务异常", 0) : error;
        } catch (JsonException e) {
            return new ErrorResponse("", "服务异常", 0);
        }
    }

    private static ClientException.Kind kindOf(int status, String code) {
        if ("AUTH_BAD_CREDENTIALS".equals(code)) {
            return ClientException.Kind.BAD_CREDENTIALS;
        }
        if ("ACCOUNT_DISABLED".equals(code)) {
            return ClientException.Kind.ACCOUNT_DISABLED;
        }
        if ("AUTH_UNAUTHORIZED".equals(code) || status == 401) {
            return ClientException.Kind.UNAUTHORIZED;
        }
        if (status == 503) {
            return ClientException.Kind.UNAVAILABLE;
        }
        if (status >= 500) {
            return ClientException.Kind.SERVER_ERROR;
        }
        return ClientException.Kind.PROTOCOL;
    }
}
