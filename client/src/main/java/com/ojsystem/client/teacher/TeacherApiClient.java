package com.ojsystem.client.teacher;

import com.fasterxml.jackson.databind.JavaType;
import com.ojsystem.client.net.ClientException;
import com.ojsystem.common.AppInfo;
import com.ojsystem.common.api.ApiPaths;
import com.ojsystem.common.api.CaseFilePayload;
import com.ojsystem.common.api.CheckResultView;
import com.ojsystem.common.api.CreateVersionRequest;
import com.ojsystem.common.api.ErrorResponse;
import com.ojsystem.common.api.FreezeResultView;
import com.ojsystem.common.api.GenerateResultView;
import com.ojsystem.common.api.ImportCasesRequest;
import com.ojsystem.common.api.ImportResultView;
import com.ojsystem.common.api.ImportedCaseView;
import com.ojsystem.common.api.LimitsRequest;
import com.ojsystem.common.api.ProblemUpsertRequest;
import com.ojsystem.common.api.ProblemView;
import com.ojsystem.common.api.PublishRequest;
import com.ojsystem.common.api.ScriptPayload;
import com.ojsystem.common.api.TalkQueueResponse;
import com.ojsystem.common.api.TeacherSubmissionDetail;
import com.ojsystem.common.api.TeacherSummaryView;
import com.ojsystem.common.api.TeacherSubmissionPage;
import com.ojsystem.common.api.VersionView;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.json.JsonException;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;

/**
 * 教师端 REST 客户端，覆盖 S5 全部 {@code /api/teacher/**} 接口。
 *
 * <p>与 {@code ServerClient} 保持一致的错误映射：连接失败为“服务不可用”，
 * 非 2xx 解析 {@link ErrorResponse}，2xx 解析失败视为协议错误。
 * 普通请求 30 秒超时，生成/检查/固化/导入/发布等长操作 180 秒。</p>
 */
public final class TeacherApiClient {

    private static final Duration NORMAL_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration LONG_TIMEOUT = Duration.ofSeconds(180);

    private final String baseUrl;
    private final String token;
    private final HttpClient http;

    public TeacherApiClient(String baseUrl, String token) {
        String normalized = baseUrl == null || baseUrl.isBlank()
                ? "http://localhost:8080"
                : baseUrl.trim();
        this.baseUrl = normalized.endsWith("/")
                ? normalized.substring(0, normalized.length() - 1)
                : normalized;
        this.token = token == null ? "" : token;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();
    }

    // ---------------------------------------------------------------- 题目

    public List<ProblemView> listProblems() throws ClientException {
        return requestList("GET", ApiPaths.TEACHER_PROBLEMS, null, NORMAL_TIMEOUT,
                ProblemView.class);
    }

    public ProblemView createProblem(ProblemUpsertRequest request) throws ClientException {
        return request("POST", ApiPaths.TEACHER_PROBLEMS, request, NORMAL_TIMEOUT,
                ProblemView.class);
    }

    public ProblemView getProblem(long problemId) throws ClientException {
        return request("GET", problemPath(problemId), null, NORMAL_TIMEOUT, ProblemView.class);
    }

    public ProblemView updateProblem(long problemId, ProblemUpsertRequest request)
            throws ClientException {
        return request("PUT", problemPath(problemId), request, NORMAL_TIMEOUT, ProblemView.class);
    }

    // ---------------------------------------------------------------- 版本

    public List<VersionView> listVersions(long problemId) throws ClientException {
        return requestList("GET", problemPath(problemId) + "/versions", null, NORMAL_TIMEOUT,
                VersionView.class);
    }

    public VersionView createVersion(long problemId, String dataSource) throws ClientException {
        return request("POST", problemPath(problemId) + "/versions",
                new CreateVersionRequest(dataSource), NORMAL_TIMEOUT, VersionView.class);
    }

    public VersionView getVersion(long versionId) throws ClientException {
        return request("GET", versionPath(versionId), null, NORMAL_TIMEOUT, VersionView.class);
    }

    public VersionView updateLimits(long versionId, LimitsRequest request) throws ClientException {
        return request("PUT", versionPath(versionId) + "/limits", request, NORMAL_TIMEOUT,
                VersionView.class);
    }

    public VersionView uploadScript(long versionId, String role, String fileName, byte[] bytes)
            throws ClientException {
        ScriptPayload payload = new ScriptPayload(fileName,
                Base64.getEncoder().encodeToString(bytes));
        return request("PUT", versionPath(versionId) + "/scripts/"
                + role.toUpperCase(Locale.ROOT), payload, LONG_TIMEOUT, VersionView.class);
    }

    // ---------------------------------------------------------------- 数据

    public List<ImportedCaseView> listCases(long versionId) throws ClientException {
        return requestList("GET", versionPath(versionId) + "/cases", null, NORMAL_TIMEOUT,
                ImportedCaseView.class);
    }

    public ImportResultView importCases(long versionId, List<NamedFile> files)
            throws ClientException {
        List<CaseFilePayload> payloads = new ArrayList<>(files.size());
        for (NamedFile file : files) {
            payloads.add(new CaseFilePayload(file.name(),
                    Base64.getEncoder().encodeToString(file.content())));
        }
        return request("POST", versionPath(versionId) + "/cases/import",
                new ImportCasesRequest(payloads), LONG_TIMEOUT, ImportResultView.class);
    }

    public GenerateResultView generate(long versionId) throws ClientException {
        return request("POST", versionPath(versionId) + "/generate", null, LONG_TIMEOUT,
                GenerateResultView.class);
    }

    public CheckResultView checkerCheck(long versionId) throws ClientException {
        return request("POST", versionPath(versionId) + "/checker-check", null, LONG_TIMEOUT,
                CheckResultView.class);
    }

    public CheckResultView healthCheck(long versionId) throws ClientException {
        return request("POST", versionPath(versionId) + "/health-check", null, LONG_TIMEOUT,
                CheckResultView.class);
    }

    public FreezeResultView freeze(long versionId) throws ClientException {
        return request("POST", versionPath(versionId) + "/freeze", null, LONG_TIMEOUT,
                FreezeResultView.class);
    }

    public VersionView reopen(long versionId) throws ClientException {
        return request("POST", versionPath(versionId) + "/reopen", null, LONG_TIMEOUT,
                VersionView.class);
    }

    public VersionView publish(long versionId, boolean confirmed) throws ClientException {
        return request("POST", versionPath(versionId) + "/publish",
                new PublishRequest(confirmed), LONG_TIMEOUT, VersionView.class);
    }

    // ---------------------------------------------------------------- 提交与讲题

    public TeacherSubmissionPage listSubmissions(Long problemId, String studentAccount,
                                                 String status, int page) throws ClientException {
        StringBuilder query = new StringBuilder();
        if (problemId != null) {
            query.append("problemId=").append(problemId).append('&');
        }
        if (studentAccount != null && !studentAccount.isBlank()) {
            query.append("studentAccount=").append(encode(studentAccount.trim())).append('&');
        }
        if (status != null && !status.isBlank()) {
            query.append("status=").append(encode(status)).append('&');
        }
        query.append("page=").append(page);
        return request("GET", ApiPaths.TEACHER_SUBMISSIONS + "?" + query, null,
                NORMAL_TIMEOUT, TeacherSubmissionPage.class);
    }

    public TeacherSubmissionDetail getSubmission(long submissionId) throws ClientException {
        return request("GET", ApiPaths.TEACHER_SUBMISSIONS_PREFIX + submissionId, null,
                NORMAL_TIMEOUT, TeacherSubmissionDetail.class);
    }

    public TalkQueueResponse talkQueue() throws ClientException {
        return request("GET", ApiPaths.TEACHER_TALK_QUEUE, null, NORMAL_TIMEOUT,
                TalkQueueResponse.class);
    }

    /** 生成/补齐讲题分析（FR-L-06）。 */
    public TeacherSummaryView requestTeachingSummary(long problemId) throws ClientException {
        return request("POST", teachingSummaryPath(problemId), java.util.Map.of(), NORMAL_TIMEOUT,
                TeacherSummaryView.class);
    }

    /** 查询讲题分析批次（FR-L-06）。 */
    public TeacherSummaryView teachingSummary(long problemId) throws ClientException {
        return request("GET", teachingSummaryPath(problemId), null, NORMAL_TIMEOUT,
                TeacherSummaryView.class);
    }

    private static String teachingSummaryPath(long problemId) {
        return ApiPaths.TEACHER_TALK_QUEUE_PREFIX + problemId + ApiPaths.AI_SUMMARY_SUFFIX;
    }

    /**
     * 教学分析聚合（FR-L-04），{@code dimension} 取 PROBLEM / KNOWLEDGE / CLASS。
     *
     * <p>返回类型使用全限定名：{@code client.teacher} 包下存在同名的界面类
     * {@link TeachingAnalysisView}，避免简单名冲突。</p>
     */
    public com.ojsystem.common.api.TeachingAnalysisView analysis(String dimension)
            throws ClientException {
        String value = dimension == null || dimension.isBlank()
                ? "PROBLEM" : dimension.trim().toUpperCase(Locale.ROOT);
        String path = ApiPaths.TEACHER_ANALYSIS + "?dimension=" + encode(value);
        return request("GET", path, null, NORMAL_TIMEOUT,
                com.ojsystem.common.api.TeachingAnalysisView.class);
    }

    /** 面向用户的错误文案：服务端业务错误优先展示其 message。 */
    public static String describe(ClientException e) {
        return switch (e.kind()) {
            case BAD_CREDENTIALS, ACCOUNT_DISABLED, UNAUTHORIZED, FORBIDDEN, UNAVAILABLE,
                 SERVER_ERROR -> e.userMessage();
            default -> {
                String message = e.getMessage();
                yield message == null || message.isBlank() ? e.userMessage() : message;
            }
        };
    }

    /** 待上传的本地文件。 */
    public record NamedFile(String name, byte[] content) {
    }

    // ---------------------------------------------------------------- 内部

    private static String problemPath(long problemId) {
        return ApiPaths.TEACHER_PROBLEMS_PREFIX + problemId;
    }

    private static String versionPath(long versionId) {
        return ApiPaths.TEACHER_VERSIONS_PREFIX + versionId;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private <T> T request(String method, String path, Object body, Duration timeout,
                          Class<T> type) throws ClientException {
        String text = send(method, path, body, timeout);
        if (type == Void.class) {
            return null;
        }
        try {
            return Json.read(text, type);
        } catch (JsonException e) {
            throw protocolError();
        }
    }

    private <T> List<T> requestList(String method, String path, Object body, Duration timeout,
                                    Class<T> elementType) throws ClientException {
        String text = send(method, path, body, timeout);
        JavaType type = Json.mapper().getTypeFactory()
                .constructCollectionType(List.class, elementType);
        try {
            return Json.mapper().readValue(text, type);
        } catch (IOException e) {
            throw protocolError();
        }
    }

    private String send(String method, String path, Object body, Duration timeout)
            throws ClientException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(timeout)
                .header("Accept", "application/json")
                .header("X-OJS-Client-Version", AppInfo.VERSION)
                .header("Authorization", "Bearer " + token);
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
            return response.body();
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

    private static ClientException protocolError() {
        return new ClientException(ClientException.Kind.PROTOCOL, 200, "", "响应格式不正确");
    }

    private static ClientException.Kind kindOf(int status, String code) {
        if ("AUTH_FORBIDDEN".equals(code) || status == 403) {
            return ClientException.Kind.FORBIDDEN;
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
