package com.ojsystem.server.http;

import com.ojsystem.common.api.ErrorCode;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.json.JsonException;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;

/** HTTP 读写与鉴权头解析的公共方法。 */
public final class HttpUtil {

    public static final int MAX_BODY_BYTES = 16 * 1024;
    private static final String JSON_CONTENT_TYPE = "application/json; charset=utf-8";

    public static String header(HttpExchange exchange, String name) {
        return exchange.getRequestHeaders().getFirst(name);
    }

    /** 读取 Bearer 令牌；缺失或格式不符返回 null。 */
    public static String bearerToken(HttpExchange exchange) {
        String authorization = header(exchange, "Authorization");
        if (authorization == null) {
            return null;
        }
        String prefix = "Bearer ";
        if (!authorization.regionMatches(true, 0, prefix, 0, prefix.length())) {
            return null;
        }
        String token = authorization.substring(prefix.length()).trim();
        return token.isEmpty() ? null : token;
    }

    public static String clientAddress(HttpExchange exchange) {
        InetSocketAddress address = exchange.getRemoteAddress();
        if (address == null) {
            return "unknown";
        }
        return address.getAddress() == null
                ? address.getHostString()
                : address.getAddress().getHostAddress();
    }

    public static void requireMethod(HttpExchange exchange, String method) {
        if (!method.equalsIgnoreCase(exchange.getRequestMethod())) {
            throw new ApiException(ErrorCode.METHOD_NOT_ALLOWED);
        }
    }

    public static <T> T readJson(HttpExchange exchange, Class<T> type) {
        return readJson(exchange, type, MAX_BODY_BYTES);
    }

    public static <T> T readJson(HttpExchange exchange, Class<T> type, int maxBytes) {
        byte[] body = readBody(exchange, maxBytes);
        if (body.length == 0) {
            throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST, "请求体不能为空");
        }
        try {
            T value = Json.read(new String(body, StandardCharsets.UTF_8), type);
            if (value == null) {
                throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST, "请求体不能为空");
            }
            return value;
        } catch (JsonException e) {
            throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST, "请求体 JSON 格式不正确");
        }
    }

    public static byte[] readBody(HttpExchange exchange) {
        return readBody(exchange, MAX_BODY_BYTES);
    }

    public static byte[] readBody(HttpExchange exchange, int maxBytes) {
        try (InputStream input = exchange.getRequestBody()) {
            byte[] body = input.readNBytes(maxBytes + 1);
            if (body.length > maxBytes) {
                throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST, "请求体过大");
            }
            return body;
        } catch (IOException e) {
            throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST, "读取请求体失败");
        }
    }

    public static void writeJson(HttpExchange exchange, int status, Object body) {
        byte[] bytes = Json.write(body).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", JSON_CONTENT_TYPE);
        try {
            exchange.sendResponseHeaders(status, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        } catch (IOException e) {
            throw new IllegalStateException("写入响应失败", e);
        }
    }

    public static void writeError(HttpExchange exchange, ErrorCode code) {
        writeJson(exchange, code.httpStatus(), com.ojsystem.common.api.ErrorResponse.of(code));
    }

    public static void writeError(HttpExchange exchange, ErrorCode code, String message) {
        writeJson(exchange, code.httpStatus(), com.ojsystem.common.api.ErrorResponse.of(code, message));
    }

    private HttpUtil() {
    }
}
