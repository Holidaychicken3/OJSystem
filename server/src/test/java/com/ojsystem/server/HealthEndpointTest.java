package com.ojsystem.server;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.Test;

class HealthEndpointTest {

    @Test
    void healthEndpointReturnsUp() throws Exception {
        ApiServer server = ApiServer.start(0);
        try {
            HttpResponse<String> response = get(server.port(), "/api/health");

            assertEquals(200, response.statusCode());
            assertEquals("application/json; charset=utf-8",
                    response.headers().firstValue("Content-Type").orElse(""));
            assertTrue(response.body().contains("\"status\":\"UP\""),
                    "健康检查应返回 UP，实际为：" + response.body());
        } finally {
            server.stop();
        }
    }

    @Test
    void unknownPathReturnsNotFound() throws Exception {
        ApiServer server = ApiServer.start(0);
        try {
            assertEquals(404, get(server.port(), "/api/unknown").statusCode());
        } finally {
            server.stop();
        }
    }

    private static HttpResponse<String> get(int port, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path)).GET().build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString(UTF_8));
    }
}
