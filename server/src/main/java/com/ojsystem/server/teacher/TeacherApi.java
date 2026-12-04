package com.ojsystem.server.teacher;

import com.ojsystem.common.api.ApiPaths;
import com.ojsystem.common.api.CheckResultView;
import com.ojsystem.common.api.CreateVersionRequest;
import com.ojsystem.common.api.ErrorCode;
import com.ojsystem.common.api.FreezeResultView;
import com.ojsystem.common.api.GenerateResultView;
import com.ojsystem.common.api.ImportCasesRequest;
import com.ojsystem.common.api.ImportResultView;
import com.ojsystem.common.api.LimitsRequest;
import com.ojsystem.common.api.ProblemUpsertRequest;
import com.ojsystem.common.api.PublishRequest;
import com.ojsystem.common.api.ScriptPayload;
import com.ojsystem.common.api.TalkQueueResponse;
import com.ojsystem.common.api.TeacherSubmissionDetail;
import com.ojsystem.common.api.TeacherSubmissionPage;
import com.ojsystem.common.api.TeachingAnalysisView;
import com.ojsystem.common.api.VersionView;
import com.ojsystem.common.model.DataSourceType;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Role;
import com.ojsystem.server.ServerContext;
import com.ojsystem.server.auth.Session;
import com.ojsystem.server.http.ApiException;
import com.ojsystem.server.http.HttpUtil;
import com.sun.net.httpserver.HttpExchange;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** 教师端 API 路由与角色校验。 */
public final class TeacherApi {

    private static final int MAX_IMPORT_BODY_BYTES = 64 * 1024 * 1024;
    private static final int MAX_SCRIPT_BODY_BYTES = 1024 * 1024;

    private final TeacherProblemService problemService;
    private final ScriptService scriptService;
    private final DataPipelineService pipelineService;
    private final TeacherSubmissionService submissionService;
    private final TalkQueueService talkQueueService;
    private final TeachingAnalysisService teachingAnalysisService;

    public TeacherApi(TeacherProblemService problemService, ScriptService scriptService,
                      DataPipelineService pipelineService,
                      TeacherSubmissionService submissionService,
                      TalkQueueService talkQueueService,
                      TeachingAnalysisService teachingAnalysisService) {
        this.problemService = problemService;
        this.scriptService = scriptService;
        this.pipelineService = pipelineService;
        this.submissionService = submissionService;
        this.talkQueueService = talkQueueService;
        this.teachingAnalysisService = teachingAnalysisService;
    }

    public void handle(HttpExchange exchange, ServerContext context) {
        Session session = requireTeacher(exchange, context);
        long teacherId = session.userId();
        String path = exchange.getRequestURI().getPath();

        if (path.equals(ApiPaths.TEACHER_PROBLEMS)) {
            if (isMethod(exchange, "POST")) {
                ProblemUpsertRequest request =
                        HttpUtil.readJson(exchange, ProblemUpsertRequest.class);
                HttpUtil.writeJson(exchange, 200, problemService.createProblem(teacherId, request));
            } else if (isMethod(exchange, "GET")) {
                HttpUtil.writeJson(exchange, 200, problemService.listProblems(teacherId));
            } else {
                throw new ApiException(ErrorCode.METHOD_NOT_ALLOWED);
            }
            return;
        }

        if (path.startsWith(ApiPaths.TEACHER_PROBLEMS_PREFIX)) {
            handleProblemPath(exchange, teacherId,
                    path.substring(ApiPaths.TEACHER_PROBLEMS_PREFIX.length()));
            return;
        }

        if (path.startsWith(ApiPaths.TEACHER_VERSIONS_PREFIX)) {
            handleVersionPath(exchange, teacherId,
                    path.substring(ApiPaths.TEACHER_VERSIONS_PREFIX.length()));
            return;
        }

        if (path.equals(ApiPaths.TEACHER_SUBMISSIONS)) {
            requireMethod(exchange, "GET");
            Map<String, String> query = query(exchange);
            Long problemId = optionalLong(query.get("problemId"));
            String account = query.get("studentAccount");
            JudgeStatus status = parseStatus(query.get("status"));
            int page = parseInt(query.getOrDefault("page", "1"), "page");
            TeacherSubmissionPage result = submissionService.list(teacherId, problemId, account,
                    status, page);
            HttpUtil.writeJson(exchange, 200, result);
            return;
        }

        if (path.startsWith(ApiPaths.TEACHER_SUBMISSIONS_PREFIX)) {
            requireMethod(exchange, "GET");
            long submissionId = parseLong(
                    path.substring(ApiPaths.TEACHER_SUBMISSIONS_PREFIX.length()),
                    ErrorCode.SUBMISSION_NOT_FOUND);
            TeacherSubmissionDetail detail = submissionService.detail(teacherId, submissionId);
            HttpUtil.writeJson(exchange, 200, detail);
            return;
        }

        if (path.equals(ApiPaths.TEACHER_ANALYSIS)) {
            requireMethod(exchange, "GET");
            Map<String, String> query = query(exchange);
            Long problemId = optionalLong(query.get("problemId"));
            TeachingAnalysisView result = teachingAnalysisService.analysis(teacherId,
                    query.get("dimension"), problemId);
            HttpUtil.writeJson(exchange, 200, result);
            return;
        }

        if (path.equals(ApiPaths.TEACHER_TALK_QUEUE)) {
            requireMethod(exchange, "GET");
            TalkQueueResponse result = talkQueueService.queue(teacherId);
            HttpUtil.writeJson(exchange, 200, result);
            return;
        }

        if (path.startsWith(ApiPaths.TEACHER_TALK_QUEUE_PREFIX)) {
            handleTeachingAnalysis(exchange, teacherId, path);
            return;
        }

        throw new ApiException(ErrorCode.NOT_FOUND);
    }

    private void handleTeachingAnalysis(HttpExchange exchange, long teacherId, String path) {
        String rest = path.substring(ApiPaths.TEACHER_TALK_QUEUE_PREFIX.length());
        if (!rest.endsWith(ApiPaths.AI_SUMMARY_SUFFIX)) {
            throw new ApiException(ErrorCode.NOT_FOUND);
        }
        String idPart = rest.substring(0, rest.length() - ApiPaths.AI_SUMMARY_SUFFIX.length());
        long problemId = parseLong(idPart, ErrorCode.TEACHER_PROBLEM_NOT_FOUND);
        if (isMethod(exchange, "POST")) {
            TeachingAnalysisService.BatchResponse result =
                    teachingAnalysisService.request(teacherId, problemId);
            HttpUtil.writeJson(exchange, result.accepted() ? 202 : 200, result.view());
            return;
        }
        if (isMethod(exchange, "GET")) {
            HttpUtil.writeJson(exchange, 200, teachingAnalysisService.get(teacherId, problemId));
            return;
        }
        throw new ApiException(ErrorCode.METHOD_NOT_ALLOWED);
    }

    private void handleProblemPath(HttpExchange exchange, long teacherId, String rest) {
        String[] parts = rest.split("/");
        long problemId = parseLong(parts[0], ErrorCode.TEACHER_PROBLEM_NOT_FOUND);
        if (parts.length == 1) {
            if (isMethod(exchange, "GET")) {
                HttpUtil.writeJson(exchange, 200,
                        problemService.getProblem(teacherId, problemId));
            } else if (isMethod(exchange, "PUT")) {
                ProblemUpsertRequest request =
                        HttpUtil.readJson(exchange, ProblemUpsertRequest.class);
                HttpUtil.writeJson(exchange, 200,
                        problemService.updateProblem(teacherId, problemId, request));
            } else {
                throw new ApiException(ErrorCode.METHOD_NOT_ALLOWED);
            }
            return;
        }
        if (parts.length == 2 && "versions".equals(parts[1])) {
            if (isMethod(exchange, "POST")) {
                CreateVersionRequest request =
                        HttpUtil.readJson(exchange, CreateVersionRequest.class);
                HttpUtil.writeJson(exchange, 200, problemService.createVersion(teacherId,
                        problemId, parseDataSource(request == null ? null : request.dataSource())));
            } else if (isMethod(exchange, "GET")) {
                HttpUtil.writeJson(exchange, 200,
                        problemService.listVersions(teacherId, problemId));
            } else {
                throw new ApiException(ErrorCode.METHOD_NOT_ALLOWED);
            }
            return;
        }
        throw new ApiException(ErrorCode.NOT_FOUND);
    }

    private void handleVersionPath(HttpExchange exchange, long teacherId, String rest) {
        String[] parts = rest.split("/");
        long versionId = parseLong(parts[0], ErrorCode.TEACHER_VERSION_NOT_FOUND);
        if (parts.length == 1) {
            requireMethod(exchange, "GET");
            HttpUtil.writeJson(exchange, 200,
                    problemService.getVersion(teacherId, versionId));
            return;
        }
        String action = parts[1];
        switch (action) {
            case "limits" -> {
                requireMethod(exchange, "PUT");
                LimitsRequest request = HttpUtil.readJson(exchange, LimitsRequest.class);
                HttpUtil.writeJson(exchange, 200,
                        problemService.updateLimits(teacherId, versionId, request));
            }
            case "scripts" -> {
                requireMethod(exchange, "PUT");
                if (parts.length != 3) {
                    throw new ApiException(ErrorCode.NOT_FOUND);
                }
                ScriptPayload request = HttpUtil.readJson(exchange, ScriptPayload.class,
                        MAX_SCRIPT_BODY_BYTES);
                VersionView view = TeacherViews.version(scriptService.upload(teacherId,
                        versionId, parts[2], request));
                HttpUtil.writeJson(exchange, 200, view);
            }
            case "cases" -> {
                if (parts.length == 3 && "import".equals(parts[2])) {
                    requireMethod(exchange, "POST");
                    ImportCasesRequest request = HttpUtil.readJson(exchange,
                            ImportCasesRequest.class, MAX_IMPORT_BODY_BYTES);
                    ImportResultView result = problemService.importCases(teacherId, versionId,
                            request);
                    HttpUtil.writeJson(exchange, 200, result);
                } else if (parts.length == 2) {
                    requireMethod(exchange, "GET");
                    HttpUtil.writeJson(exchange, 200,
                            problemService.listCases(teacherId, versionId));
                } else {
                    throw new ApiException(ErrorCode.NOT_FOUND);
                }
            }
            case "generate" -> {
                requireMethod(exchange, "POST");
                GenerateResultView result = pipelineService.generate(teacherId, versionId);
                HttpUtil.writeJson(exchange, 200, result);
            }
            case "checker-check" -> {
                requireMethod(exchange, "POST");
                CheckResultView result = pipelineService.checkConsistency(teacherId, versionId);
                HttpUtil.writeJson(exchange, 200, result);
            }
            case "health-check" -> {
                requireMethod(exchange, "POST");
                CheckResultView result = pipelineService.healthCheck(teacherId, versionId);
                HttpUtil.writeJson(exchange, 200, result);
            }
            case "freeze" -> {
                requireMethod(exchange, "POST");
                FreezeResultView result = pipelineService.freeze(teacherId, versionId);
                HttpUtil.writeJson(exchange, 200, result);
            }
            case "reopen" -> {
                requireMethod(exchange, "POST");
                HttpUtil.writeJson(exchange, 200,
                        problemService.reopen(teacherId, versionId));
            }
            case "publish" -> {
                requireMethod(exchange, "POST");
                PublishRequest request = HttpUtil.readJson(exchange, PublishRequest.class);
                HttpUtil.writeJson(exchange, 200,
                        problemService.publish(teacherId, versionId, request));
            }
            default -> throw new ApiException(ErrorCode.NOT_FOUND);
        }
    }

    private static Session requireTeacher(HttpExchange exchange, ServerContext context) {
        String token = HttpUtil.bearerToken(exchange);
        if (token == null) {
            throw new ApiException(ErrorCode.AUTH_UNAUTHORIZED);
        }
        Session session = context.authService().requireSession(token);
        if (session.role() != Role.TEACHER) {
            throw new ApiException(ErrorCode.AUTH_FORBIDDEN);
        }
        return session;
    }

    private static void requireMethod(HttpExchange exchange, String method) {
        HttpUtil.requireMethod(exchange, method);
    }

    private static boolean isMethod(HttpExchange exchange, String method) {
        return method.equalsIgnoreCase(exchange.getRequestMethod());
    }

    private static long parseLong(String raw, ErrorCode errorCode) {
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw new ApiException(errorCode);
        }
    }

    private static Long optionalLong(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST, "题目编号格式不正确");
        }
    }

    private static int parseInt(String raw, String field) {
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST, field + " 格式不正确");
        }
    }

    private static JudgeStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return JudgeStatus.valueOf(raw);
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST, "判题状态不合法");
        }
    }

    private static DataSourceType parseDataSource(String raw) {
        try {
            return DataSourceType.valueOf(raw == null ? "" : raw.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.PROBLEM_FIELD_INVALID,
                    "dataSource: 必须为 IMPORTED 或 GENERATED");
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
