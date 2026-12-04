package com.ojsystem.server.student;

import com.ojsystem.common.api.ApiPaths;
import com.ojsystem.common.api.ErrorCode;
import com.ojsystem.common.api.StudentProblemDetail;
import com.ojsystem.common.api.StudentProblemView;
import com.ojsystem.common.model.Role;
import com.ojsystem.server.ServerContext;
import com.ojsystem.server.auth.Session;
import com.ojsystem.server.http.ApiException;
import com.ojsystem.server.http.HttpUtil;
import com.sun.net.httpserver.HttpExchange;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 学生端题目 API：仅 STUDENT 角色可访问。 */
public final class StudentApi {

    private final StudentProblemService problemService;
    private final StudentAnalysisService analysisService;
    private final StudentChecklistService checklistService;

    public StudentApi(StudentProblemService problemService,
                      StudentAnalysisService analysisService,
                      StudentChecklistService checklistService) {
        this.problemService = problemService;
        this.analysisService = analysisService;
        this.checklistService = checklistService;
    }

    public void handle(HttpExchange exchange, ServerContext context) {
        Session session = requireStudent(exchange, context);
        String path = exchange.getRequestURI().getPath();

        if (ApiPaths.STUDENT_CHECKLIST.equals(path)) {
            requireMethod(exchange, "GET");
            HttpUtil.writeJson(exchange, 200, checklistService.checklist(session.userId()));
            return;
        }

        if (ApiPaths.STUDENT_PROBLEMS.equals(path)) {
            requireMethod(exchange, "GET");
            Map<String, String> query = query(exchange);
            List<StudentProblemView> result = problemService.list(session.userId(),
                    query.get("knowledge"), query.get("difficulty"), query.get("status"));
            HttpUtil.writeJson(exchange, 200, result);
            return;
        }

        if (path.startsWith(ApiPaths.STUDENT_PROBLEMS_PREFIX)) {
            requireMethod(exchange, "GET");
            long problemId = parseLong(
                    path.substring(ApiPaths.STUDENT_PROBLEMS_PREFIX.length()));
            StudentProblemDetail detail = problemService.detail(problemId);
            HttpUtil.writeJson(exchange, 200, detail);
            return;
        }

        if (path.startsWith(ApiPaths.STUDENT_SUBMISSIONS_PREFIX)) {
            handleAnalysis(exchange, session, path);
            return;
        }

        throw new ApiException(ErrorCode.NOT_FOUND);
    }

    private void handleAnalysis(HttpExchange exchange, Session session, String path) {
        String rest = path.substring(ApiPaths.STUDENT_SUBMISSIONS_PREFIX.length());
        if (!rest.endsWith(ApiPaths.ANALYSIS_SUFFIX)) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }
        String idPart = rest.substring(0, rest.length() - ApiPaths.ANALYSIS_SUFFIX.length());
        long submissionId = parseLong(idPart, ErrorCode.SUBMISSION_NOT_FOUND);
        if ("POST".equalsIgnoreCase(exchange.getRequestMethod())) {
            StudentAnalysisService.AnalysisTaskResponse result =
                    analysisService.request(session.userId(), submissionId);
            HttpUtil.writeJson(exchange, result.accepted() ? 202 : 200, result.view());
            return;
        }
        if ("GET".equalsIgnoreCase(exchange.getRequestMethod())) {
            HttpUtil.writeJson(exchange, 200,
                    analysisService.get(session.userId(), submissionId));
            return;
        }
        throw new ApiException(ErrorCode.METHOD_NOT_ALLOWED);
    }

    private static Session requireStudent(HttpExchange exchange, ServerContext context) {
        Session session = context.authService().requireSession(requireToken(exchange));
        if (session.role() != Role.STUDENT) {
            throw new ApiException(ErrorCode.AUTH_FORBIDDEN);
        }
        return session;
    }

    private static String requireToken(HttpExchange exchange) {
        String token = HttpUtil.bearerToken(exchange);
        if (token == null) {
            throw new ApiException(ErrorCode.AUTH_UNAUTHORIZED);
        }
        return token;
    }

    private static void requireMethod(HttpExchange exchange, String method) {
        HttpUtil.requireMethod(exchange, method);
    }

    private static long parseLong(String raw) {
        return parseLong(raw, ErrorCode.PROBLEM_NOT_FOUND);
    }

    private static long parseLong(String raw, ErrorCode errorCode) {
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw new ApiException(errorCode);
        }
    }

    private static Map<String, String> query(HttpExchange exchange) {
        Map<String, String> values = new HashMap<>();
        String raw = exchange.getRequestURI().getRawQuery();
        if (raw == null || raw.isBlank()) {
            return values;
        }
        for (String pair : raw.split("&")) {
            int index = pair.indexOf('=');
            String key = index < 0 ? pair : pair.substring(0, index);
            String value = index < 0 ? "" : pair.substring(index + 1);
            values.put(URLDecoder.decode(key, StandardCharsets.UTF_8),
                    URLDecoder.decode(value, StandardCharsets.UTF_8));
        }
        return values;
    }
}
