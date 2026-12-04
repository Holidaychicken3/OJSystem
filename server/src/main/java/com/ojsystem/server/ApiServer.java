package com.ojsystem.server;

import com.ojsystem.common.HealthStatus;
import com.ojsystem.common.api.ApiPaths;
import com.ojsystem.common.api.ErrorCode;
import com.ojsystem.common.api.LoginRequest;
import com.ojsystem.common.api.OkResponse;
import com.ojsystem.common.api.RegisterRequest;
import com.ojsystem.common.api.SubmitRequest;
import com.ojsystem.server.auth.Session;
import com.ojsystem.server.db.DataAccessException;
import com.ojsystem.server.http.ApiException;
import com.ojsystem.server.http.HttpUtil;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 服务端 HTTP 容器与路由。
 *
 * <p>路由：{@code /api/health}、{@code /api/auth/login}、{@code /api/auth/logout}、
 * {@code /api/auth/session}、{@code /api/events}。SSE 连接会长期占用工作线程，
 * 因此使用可缓存的守护线程池，而不是固定大小线程池。</p>
 */
public final class ApiServer {

    private static final Logger log = LoggerFactory.getLogger(ApiServer.class);
    private static final int MAX_SUBMIT_BODY_BYTES = 128 * 1024;
    private static final Set<String> KNOWN_PATHS = Set.of(
            ApiPaths.HEALTH, ApiPaths.LOGIN, ApiPaths.REGISTER, ApiPaths.LOGOUT,
            ApiPaths.SESSION, ApiPaths.EVENTS);

    private final HttpServer httpServer;
    private final ExecutorService executor;
    private final Supplier<ServerContext> contextSupplier;
    private volatile ServerContext resolvedContext;

    private ApiServer(HttpServer httpServer, ExecutorService executor,
                      Supplier<ServerContext> contextSupplier) {
        this.httpServer = httpServer;
        this.executor = executor;
        this.contextSupplier = contextSupplier;
    }

    /** 生产入口：数据库与事件中心在首次访问需鉴权的接口时才初始化，健康检查不依赖数据库。 */
    public static ApiServer start(int port) throws IOException {
        return start(port, ServerContext::fromEnvironment);
    }

    /** 测试入口：注入已完成装配的上下文。 */
    public static ApiServer start(int port, ServerContext context) throws IOException {
        return start(port, () -> context);
    }

    private static ApiServer start(int port, Supplier<ServerContext> contextSupplier)
            throws IOException {
        HttpServer httpServer = HttpServer.create(new InetSocketAddress(port), 0);
        AtomicInteger threadIndex = new AtomicInteger();
        ExecutorService executor = Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, "oj-http-" + threadIndex.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        httpServer.setExecutor(executor);

        ApiServer server = new ApiServer(httpServer, executor, contextSupplier);
        httpServer.createContext("/", server::handle);
        httpServer.start();

        log.info("Server started | port={} | health=http://localhost:{}{}",
                server.port(), server.port(), ApiPaths.HEALTH);
        return server;
    }

    public int port() {
        return httpServer.getAddress().getPort();
    }

    public void stop() {
        httpServer.stop(0);
        executor.shutdownNow();
        ServerContext current = resolvedContext;
        if (current != null) {
            current.stop();
        }
        log.info("Server stopped | port={}", port());
    }

    private void handle(HttpExchange exchange) {
        try (exchange) {
            route(exchange);
        }
    }

    private void route(HttpExchange exchange) {
        String path = exchange.getRequestURI().getPath();
        if (ApiPaths.HEALTH.equals(path)) {
            handleHealth(exchange);
            return;
        }
        if (!KNOWN_PATHS.contains(path) && !isSubmissionPath(path) && !isTeacherPath(path)
                && !isStudentPath(path)) {
            HttpUtil.writeError(exchange, ErrorCode.NOT_FOUND);
            return;
        }

        ServerContext context;
        try {
            context = context();
        } catch (RuntimeException e) {
            log.error("Server context initialization failed", e);
            HttpUtil.writeError(exchange, ErrorCode.SERVICE_UNAVAILABLE);
            return;
        }

        try {
            if (isTeacherPath(path)) {
                context.teacherApi().handle(exchange, context);
                return;
            }
            if (isStudentPath(path)) {
                context.studentApi().handle(exchange, context);
                return;
            }
            switch (path) {
                case ApiPaths.LOGIN -> handleLogin(exchange, context);
                case ApiPaths.REGISTER -> handleRegister(exchange, context);
                case ApiPaths.LOGOUT -> handleLogout(exchange, context);
                case ApiPaths.SESSION -> handleSession(exchange, context);
                case ApiPaths.EVENTS -> handleEvents(exchange, context);
                case ApiPaths.SUBMISSIONS -> handleSubmissions(exchange, context);
                default -> {
                    if (path.startsWith(ApiPaths.SUBMISSION_PREFIX)) {
                        handleSubmissionResult(exchange, context, path);
                    } else {
                        HttpUtil.writeError(exchange, ErrorCode.NOT_FOUND);
                    }
                }
            }
        } catch (ApiException e) {
            writeErrorIfPossible(exchange, e.code(), e.getMessage());
        } catch (DataAccessException e) {
            log.error("Database unavailable while handling {}", path, e);
            writeErrorIfPossible(exchange, ErrorCode.SERVICE_UNAVAILABLE, null);
        } catch (RuntimeException e) {
            log.error("Unhandled server error while handling {}", path, e);
            writeErrorIfPossible(exchange, ErrorCode.INTERNAL_ERROR, null);
        }
    }

    private void handleLogin(HttpExchange exchange, ServerContext context) {
        HttpUtil.requireMethod(exchange, "POST");
        LoginRequest request = HttpUtil.readJson(exchange, LoginRequest.class);
        HttpUtil.writeJson(exchange, 200, context.authService().login(
                request.account(), request.password(), HttpUtil.clientAddress(exchange)));
    }

    private void handleRegister(HttpExchange exchange, ServerContext context) {
        HttpUtil.requireMethod(exchange, "POST");
        RegisterRequest request = HttpUtil.readJson(exchange, RegisterRequest.class);
        HttpUtil.writeJson(exchange, 201, context.authService().register(
                request, HttpUtil.clientAddress(exchange)));
    }

    private void handleLogout(HttpExchange exchange, ServerContext context) {
        HttpUtil.requireMethod(exchange, "POST");
        String token = requireToken(exchange);
        context.authService().logout(token, HttpUtil.clientAddress(exchange));
        context.eventHub().closeToken(token);
        HttpUtil.writeJson(exchange, 200, OkResponse.yes());
    }

    private void handleSession(HttpExchange exchange, ServerContext context) {
        HttpUtil.requireMethod(exchange, "GET");
        HttpUtil.writeJson(exchange, 200, context.authService().session(requireToken(exchange)));
    }

    private void handleEvents(HttpExchange exchange, ServerContext context) {
        HttpUtil.requireMethod(exchange, "GET");
        context.sseEndpoint().handle(exchange);
    }

    private void handleSubmissions(HttpExchange exchange, ServerContext context) {
        String method = exchange.getRequestMethod();
        if ("GET".equalsIgnoreCase(method)) {
            handleSubmissionHistory(exchange, context);
            return;
        }
        if (!"POST".equalsIgnoreCase(method)) {
            throw new ApiException(ErrorCode.METHOD_NOT_ALLOWED);
        }
        Session session = context.authService().requireSession(requireToken(exchange));
        SubmitRequest request = HttpUtil.readJson(exchange, SubmitRequest.class,
                MAX_SUBMIT_BODY_BYTES);
        HttpUtil.writeJson(exchange, 200, context.submissionService().submit(
                session.userId(), request.problemId(), request.code()));
    }

    private void handleSubmissionHistory(HttpExchange exchange, ServerContext context) {
        Session session = context.authService().requireSession(requireToken(exchange));
        String rawQuery = exchange.getRequestURI().getRawQuery();
        Long problemId = null;
        int page = 1;
        if (rawQuery != null && !rawQuery.isBlank()) {
            for (String pair : rawQuery.split("&")) {
                int index = pair.indexOf('=');
                String key = index < 0 ? pair : pair.substring(0, index);
                String value = index < 0 ? "" : URLDecoder.decode(
                        pair.substring(index + 1), StandardCharsets.UTF_8);
                if ("problemId".equals(key) && !value.isBlank()) {
                    try {
                        problemId = Long.parseLong(value);
                    } catch (NumberFormatException e) {
                        throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST,
                                "problemId 不合法");
                    }
                } else if ("page".equals(key) && !value.isBlank()) {
                    try {
                        page = Integer.parseInt(value);
                    } catch (NumberFormatException e) {
                        throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST,
                                "page 不合法");
                    }
                }
            }
        }
        HttpUtil.writeJson(exchange, 200,
                context.submissionService().history(session.userId(), problemId, page));
    }

    private void handleSubmissionResult(HttpExchange exchange, ServerContext context, String path) {
        HttpUtil.requireMethod(exchange, "GET");
        Session session = context.authService().requireSession(requireToken(exchange));
        String raw = path.substring(ApiPaths.SUBMISSION_PREFIX.length());
        long submissionId;
        try {
            submissionId = Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw new ApiException(ErrorCode.SUBMISSION_NOT_FOUND);
        }
        HttpUtil.writeJson(exchange, 200,
                context.submissionService().result(session.userId(), submissionId));
    }

    private static boolean isSubmissionPath(String path) {
        return ApiPaths.SUBMISSIONS.equals(path) || path.startsWith(ApiPaths.SUBMISSION_PREFIX);
    }

    private static boolean isTeacherPath(String path) {
        return ApiPaths.TEACHER_PROBLEMS.equals(path) || path.startsWith("/api/teacher/");
    }

    private static boolean isStudentPath(String path) {
        return ApiPaths.STUDENT_PROBLEMS.equals(path) || path.startsWith("/api/student/");
    }

    private static String requireToken(HttpExchange exchange) {
        String token = HttpUtil.bearerToken(exchange);
        if (token == null) {
            throw new ApiException(ErrorCode.AUTH_UNAUTHORIZED);
        }
        return token;
    }

    private static void handleHealth(HttpExchange exchange) {
        HttpUtil.requireMethod(exchange, "GET");
        byte[] body = HealthStatus.up().toJson().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        try {
            exchange.sendResponseHeaders(200, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        } catch (IOException e) {
            throw new IllegalStateException("写入健康检查响应失败", e);
        }
    }

    private static void writeErrorIfPossible(HttpExchange exchange, ErrorCode code, String message) {
        // SSE 已开始推流时响应头已发送，不能再写错误体，只记录
        if (exchange.getResponseCode() != -1) {
            log.debug("Response already started, error suppressed | code={}", code);
            return;
        }
        if (message == null) {
            HttpUtil.writeError(exchange, code);
        } else {
            HttpUtil.writeError(exchange, code, message);
        }
    }

    private ServerContext context() {
        ServerContext current = resolvedContext;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            current = resolvedContext;
            if (current == null) {
                current = contextSupplier.get();
                resolvedContext = current;
                current.start();
            }
            return current;
        }
    }
}
