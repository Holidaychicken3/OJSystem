package com.ojsystem.client.student;

import com.fasterxml.jackson.databind.JavaType;
import com.ojsystem.client.net.ClientException;
import com.ojsystem.common.AppInfo;
import com.ojsystem.common.api.AnalysisTaskView;
import com.ojsystem.common.api.ApiPaths;
import com.ojsystem.common.api.ErrorResponse;
import com.ojsystem.common.api.StudentProblemDetail;
import com.ojsystem.common.api.StudentProblemView;
import com.ojsystem.common.api.StudentSubmissionPage;
import com.ojsystem.common.api.SubmitRequest;
import com.ojsystem.common.api.SubmitResponse;
import com.ojsystem.common.api.SubmissionResultResponse;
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
import java.util.List;

/** 学生端 REST 客户端，覆盖 S6 的学生题目、提交与历史接口。 */
public final class StudentApiClient {

    private static final Duration NORMAL_TIMEOUT = Duration.ofSeconds(30);

    private final String baseUrl;
    private final String token;
    private final HttpClient http;

    public StudentApiClient(String baseUrl, String token) {
        String normalized = baseUrl == null || baseUrl.isBlank()
                ? "http://localhost:8080" : baseUrl.trim();
        this.baseUrl = normalized.endsWith("/")
                ? normalized.substring(0, normalized.length() - 1) : normalized;
        this.token = token == null ? "" : token;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    }

    public List<StudentProblemView> listProblems(String knowledge, String difficulty,
                                                 String status) throws ClientException {
        StringBuilder query = new StringBuilder();
        append(query, "knowledge", knowledge);
        append(query, "difficulty", difficulty);
        append(query, "status", status);
        String path = ApiPaths.STUDENT_PROBLEMS
                + (query.length() == 0 ? "" : "?" + query);
        return requestList(path, StudentProblemView.class);
    }

    public StudentProblemDetail getProblem(long problemId) throws ClientException {
        return request(ApiPaths.STUDENT_PROBLEMS_PREFIX + problemId, null,
                StudentProblemDetail.class);
    }

    public SubmitResponse submit(long problemId, String code) throws ClientException {
        return request(ApiPaths.SUBMISSIONS, new SubmitRequest(problemId, code),
                SubmitResponse.class);
    }

    public SubmissionResultResponse getResult(long submissionId) throws ClientException {
        return request(ApiPaths.SUBMISSION_PREFIX + submissionId, null,
                SubmissionResultResponse.class);
    }

    /** 创建/复用 AI 分析任务（FR-A-01）。 */
    public AnalysisTaskView requestAnalysis(long submissionId) throws ClientException {
        return request(analysisPath(submissionId), java.util.Map.of(), AnalysisTaskView.class);
    }

    /** 查询 AI 分析状态与结果（FR-S-07.4）。 */
    public AnalysisTaskView analysis(long submissionId) throws ClientException {
        return request(analysisPath(submissionId), null, AnalysisTaskView.class);
    }

    private static String analysisPath(long submissionId) {
        return ApiPaths.STUDENT_SUBMISSIONS_PREFIX + submissionId + ApiPaths.ANALYSIS_SUFFIX;
    }

    public StudentSubmissionPage history(Long problemId, int page) throws ClientException {
        StringBuilder query = new StringBuilder();
        if (problemId != null) {
            query.append("problemId=").append(problemId).append('&');
        }
        query.append("page=").append(page);
        return request(ApiPaths.SUBMISSIONS + "?" + query, null, StudentSubmissionPage.class);
    }

    /**
     * 本人自查清单（FR-L-02）。
     *
     * <p>返回类型使用全限定名：{@code client.student} 包下存在同名的界面类
     * {@link StudentChecklistView}，避免简单名冲突。</p>
     */
    public com.ojsystem.common.api.StudentChecklistView checklist() throws ClientException {
        return request(ApiPaths.STUDENT_CHECKLIST, null,
                com.ojsystem.common.api.StudentChecklistView.class);
    }

    /** 面向用户的错误文案：业务错误优先展示服务端 message。 */
    public static String describe(ClientException e) {
        if (e.kind() == ClientException.Kind.UNAVAILABLE) {
            return "服务不可用（连接失败），请检查网络或确认服务已启动";
        }
        if (e.kind() == ClientException.Kind.SERVER_ERROR) {
            return "服务异常，请稍后重试";
        }
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.userMessage() : message;
    }

    private static void append(StringBuilder query, String key, String value) {
        if (value != null && !value.isBlank()) {
            query.append(key).append('=').append(
                    URLEncoder.encode(value.trim(), StandardCharsets.UTF_8)).append('&');
        }
    }

    private <T> T request(String path, Object body, Class<T> type) throws ClientException {
        String text = send(path, body);
        try {
            return Json.read(text, type);
        } catch (JsonException e) {
            throw protocolError();
        }
    }

    private <T> List<T> requestList(String path, Class<T> elementType) throws ClientException {
        String text = send(path, null);
        JavaType type = Json.mapper().getTypeFactory()
                .constructCollectionType(List.class, elementType);
        try {
            return Json.mapper().readValue(text, type);
        } catch (IOException e) {
            throw protocolError();
        }
    }

    private String send(String path, Object body) throws ClientException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                .timeout(NORMAL_TIMEOUT)
                .header("Accept", "application/json")
                .header("X-OJS-Client-Version", AppInfo.VERSION)
                .header("Authorization", "Bearer " + token);
        if (body == null) {
            builder.GET();
        } else {
            builder.header("Content-Type", "application/json; charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(Json.write(body),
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
