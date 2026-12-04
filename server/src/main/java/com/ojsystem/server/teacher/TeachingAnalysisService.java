package com.ojsystem.server.teacher;

import com.ojsystem.common.api.AnalysisDefectView;
import com.ojsystem.common.api.AnalysisResultView;
import com.ojsystem.common.api.ErrorCode;
import com.ojsystem.common.api.TeacherSummaryItemView;
import com.ojsystem.common.api.TeacherSummaryView;
import com.ojsystem.common.api.TeachingAnalysisView;
import com.ojsystem.common.model.AiAnalysis;
import com.ojsystem.common.model.AnalysisStatus;
import com.ojsystem.common.model.AnalysisType;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.Submission;
import com.ojsystem.server.ai.AiConfig;
import com.ojsystem.server.ai.AnalysisViews;
import com.ojsystem.server.dao.AnalysisDao;
import com.ojsystem.server.dao.ProblemDao;
import com.ojsystem.server.dao.SubmissionDao;
import com.ojsystem.server.http.ApiException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 教师讲题队列的 AI 错误类型总结（FR-L-06）。
 *
 * <p>只处理本人题目当前版本下的 WA/TLE/MLE 提交；成功项复用缓存，失败项可重试。</p>
 */
public final class TeachingAnalysisService {

    private static final Set<JudgeStatus> TARGET_STATUSES = EnumSet.of(
            JudgeStatus.WRONG_ANSWER,
            JudgeStatus.TIME_LIMIT_EXCEEDED,
            JudgeStatus.MEMORY_LIMIT_EXCEEDED);

    private final ProblemDao problemDao;
    private final SubmissionDao submissionDao;
    private final AnalysisDao analysisDao;
    private final AiConfig config;

    public TeachingAnalysisService(ProblemDao problemDao, SubmissionDao submissionDao,
                                   AnalysisDao analysisDao, AiConfig config) {
        this.problemDao = problemDao;
        this.submissionDao = submissionDao;
        this.analysisDao = analysisDao;
        this.config = config;
    }

    /** 批量入队/重试；accepted=true 表示至少有新增或重置任务（HTTP 202）。 */
    public BatchResponse request(long teacherId, long problemId) {
        Problem problem = requireOwned(teacherId, problemId);
        long versionId = requireVersion(problem);
        Candidates candidates = loadCandidates(problemId, versionId);
        boolean accepted = false;
        for (Submission submission : candidates.items()) {
            String cacheKey = cacheKey(versionId, submission);
            Optional<AiAnalysis> existing = analysisDao.findByCacheKey(cacheKey);
            if (existing.isEmpty()) {
                analysisDao.insertPending(submission.id(), versionId, submission.codeHash(),
                        AnalysisType.TEACHING_SUMMARY, cacheKey, Instant.now());
                accepted = true;
                continue;
            }
            AiAnalysis analysis = existing.get();
            if (analysis.status() == AnalysisStatus.FAILED
                    || analysis.status() == AnalysisStatus.TIMEOUT) {
                accepted |= analysisDao.resetForRetry(analysis.id());
            }
        }
        TeacherSummaryView view = summary(problemId, versionId, candidates);
        return new BatchResponse(view, accepted);
    }

    public TeacherSummaryView get(long teacherId, long problemId) {
        Problem problem = requireOwned(teacherId, problemId);
        long versionId = requireVersion(problem);
        return summary(problemId, versionId, loadCandidates(problemId, versionId));
    }

    /**
     * 按题目/知识点/班级聚合统计（FR-L-04），数据范围限定教师本人题目。
     */
    public TeachingAnalysisView analysis(long teacherId, String rawDimension, Long problemId) {
        Dimension dimension = parseDimension(rawDimension);
        if (problemId != null) {
            requireOwned(teacherId, problemId);
        }
        List<AnalysisRow> rows = submissionDao.listAnalysisRows(teacherId, problemId);
        return build(rows, dimension, Instant.now());
    }

    static TeachingAnalysisView build(List<AnalysisRow> rows, Dimension dimension,
                                      Instant generatedAt) {
        Map<String, Group> groups = new LinkedHashMap<>();
        for (AnalysisRow row : rows) {
            JudgeStatus status = parseStatus(row.status());
            if (status == null) {
                continue;
            }
            String category = status == JudgeStatus.ACCEPTED ? null
                    : ErrorClassifier.classify(status, row.passedCases(), row.totalCases(),
                    row.reasonCodeList());
            for (Map.Entry<String, String> key : groupKeys(row, dimension).entrySet()) {
                groups.computeIfAbsent(key.getKey(), ignored -> new Group(key.getKey(),
                        key.getValue())).accept(row, status, category);
            }
        }
        List<TeachingAnalysisView.Item> items = new ArrayList<>();
        for (Group group : groups.values()) {
            items.add(group.toItem());
        }
        items.sort((left, right) -> {
            int byFailure = compareRateDesc(left.failureRate(), right.failureRate());
            if (byFailure != 0) {
                return byFailure;
            }
            int byCount = Integer.compare(right.submissionCount(), left.submissionCount());
            if (byCount != 0) {
                return byCount;
            }
            int byLabel = left.label().compareTo(right.label());
            return byLabel != 0 ? byLabel : left.key().compareTo(right.key());
        });
        long generated = generatedAt == null ? System.currentTimeMillis() : generatedAt.toEpochMilli();
        return new TeachingAnalysisView(dimension.name(), generated, ErrorClassifier.RULE_VERSION,
                items);
    }

    private static int compareRateDesc(Double left, Double right) {
        if (left == null && right == null) {
            return 0;
        }
        if (left == null) {
            return 1;
        }
        if (right == null) {
            return -1;
        }
        return Double.compare(right, left);
    }

    /** 返回该提交在指定维度下归属的分组（key -> label）。 */
    private static Map<String, String> groupKeys(AnalysisRow row, Dimension dimension) {
        Map<String, String> keys = new LinkedHashMap<>();
        switch (dimension) {
            case PROBLEM -> keys.put(String.valueOf(row.problemId()), row.problemTitle());
            case CLASS -> {
                String className = row.className() == null ? "" : row.className().trim();
                String label = className.isEmpty() ? "未分班" : className;
                keys.put(label, label);
            }
            case KNOWLEDGE -> {
                String raw = row.knowledgePoints() == null ? "" : row.knowledgePoints();
                for (String part : raw.split("[,，]")) {
                    String point = part.trim();
                    if (!point.isEmpty()) {
                        keys.putIfAbsent(point, point);
                    }
                }
                if (keys.isEmpty()) {
                    keys.put("未标注", "未标注");
                }
            }
        }
        return keys;
    }

    private static Dimension parseDimension(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST,
                    "dimension 必须为 PROBLEM、KNOWLEDGE 或 CLASS");
        }
        try {
            return Dimension.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST,
                    "dimension 必须为 PROBLEM、KNOWLEDGE 或 CLASS");
        }
    }

    private static JudgeStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return JudgeStatus.valueOf(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** 聚合维度。 */
    enum Dimension {
        PROBLEM,
        KNOWLEDGE,
        CLASS
    }

    /** 单个分组的累计状态。 */
    private static final class Group {
        private final String key;
        private final String label;
        private final Set<Long> problems = new TreeSet<>();
        private final Set<Long> submissions = new TreeSet<>();
        private final Set<Long> students = new TreeSet<>();
        private final Set<Long> passedStudents = new TreeSet<>();
        private final Set<Long> failedStudents = new TreeSet<>();
        private final Map<String, Integer> errorDistribution = new TreeMap<>();
        private long elapsedSum;
        private int elapsedCount;

        private Group(String key, String label) {
            this.key = key;
            this.label = label;
        }

        private void accept(AnalysisRow row, JudgeStatus status, String category) {
            problems.add(row.problemId());
            submissions.add(row.submissionId());
            students.add(row.studentId());
            if (status == JudgeStatus.ACCEPTED) {
                passedStudents.add(row.studentId());
            }
            if (status == JudgeStatus.WRONG_ANSWER
                    || status == JudgeStatus.TIME_LIMIT_EXCEEDED
                    || status == JudgeStatus.MEMORY_LIMIT_EXCEEDED) {
                failedStudents.add(row.studentId());
            }
            if (row.elapsedMs() != null) {
                elapsedSum += row.elapsedMs();
                elapsedCount++;
            }
            if (category != null) {
                errorDistribution.merge(category, 1, Integer::sum);
            }
        }

        private TeachingAnalysisView.Item toItem() {
            int submitted = students.size();
            Double passRate = submitted == 0 ? null
                    : (double) passedStudents.size() / submitted;
            Double failureRate = submitted == 0 ? null
                    : (double) failedStudents.size() / submitted;
            double averageElapsed = elapsedCount == 0 ? 0.0
                    : Math.round((double) elapsedSum / elapsedCount);
            return new TeachingAnalysisView.Item(key, label, problems.size(), submissions.size(),
                    submitted, passedStudents.size(), passRate, failedStudents.size(), failureRate,
                    averageElapsed, new TreeMap<>(errorDistribution), List.copyOf(submissions));
        }
    }

    private TeacherSummaryView summary(long problemId, long versionId, Candidates candidates) {
        Map<Long, AiAnalysis> bySubmission = new HashMap<>();
        for (AiAnalysis analysis : analysisDao.findByVersionAndType(versionId,
                AnalysisType.TEACHING_SUMMARY)) {
            bySubmission.putIfAbsent(analysis.submissionId(), analysis);
        }
        List<TeacherSummaryItemView> items = new ArrayList<>();
        boolean anyPending = false;
        int succeeded = 0;
        int failed = 0;
        for (Submission submission : candidates.items()) {
            AiAnalysis analysis = bySubmission.get(submission.id());
            if (analysis == null) {
                continue;
            }
            if (analysis.status() == AnalysisStatus.PENDING
                    || analysis.status() == AnalysisStatus.RUNNING) {
                anyPending = true;
            } else if (analysis.status() == AnalysisStatus.SUCCEEDED) {
                succeeded++;
            } else {
                failed++;
            }
            items.add(toItem(submission.id(), analysis));
        }
        String batchStatus;
        if (items.isEmpty()) {
            batchStatus = "EMPTY";
        } else if (anyPending) {
            batchStatus = "RUNNING";
        } else if (failed == 0) {
            batchStatus = "SUCCEEDED";
        } else if (succeeded == 0) {
            batchStatus = "FAILED";
        } else {
            batchStatus = "PARTIAL";
        }
        return new TeacherSummaryView(problemId, versionId, batchStatus, candidates.truncated(),
                System.currentTimeMillis(), items);
    }

    private static TeacherSummaryItemView toItem(long submissionId, AiAnalysis analysis) {
        AnalysisResultView result = AnalysisViews.result(analysis.resultJson());
        String label = "UNKNOWN";
        String summary = null;
        List<Integer> evidenceLines = List.of();
        String errorCode = result == null ? null : result.errorCode();
        if (result != null && result.defects() != null && !result.defects().isEmpty()) {
            AnalysisDefectView first = result.defects().get(0);
            label = first.type();
            summary = result.summary() == null || result.summary().isBlank()
                    ? first.reason() : result.summary();
            evidenceLines = first.endLine() > first.startLine()
                    ? List.of(first.startLine(), first.endLine())
                    : List.of(first.startLine());
        } else if (result != null) {
            summary = result.summary();
        }
        return new TeacherSummaryItemView(submissionId, analysis.id(),
                analysis.status().name(), analysis.status() == AnalysisStatus.SUCCEEDED,
                label, summary, evidenceLines, errorCode);
    }

    private Problem requireOwned(long teacherId, long problemId) {
        return problemDao.findById(problemId)
                .filter(problem -> problem.createdBy() == teacherId)
                .orElseThrow(() -> new ApiException(ErrorCode.AUTH_FORBIDDEN));
    }

    private static long requireVersion(Problem problem) {
        if (problem.currentVersionId() == null) {
            throw new ApiException(ErrorCode.ANALYSIS_NOT_APPLICABLE, "题目尚未发布可用版本");
        }
        return problem.currentVersionId();
    }

    private Candidates loadCandidates(long problemId, long versionId) {
        int maxItems = Math.max(1, config.teachingMaxItems());
        List<Submission> rows = submissionDao.findForAnalysis(problemId, versionId,
                List.copyOf(TARGET_STATUSES), maxItems + 1);
        boolean truncated = rows.size() > maxItems;
        return new Candidates(truncated ? rows.subList(0, maxItems) : rows, truncated);
    }

    private static String cacheKey(long versionId, Submission submission) {
        return "TEACHING:" + versionId + ":" + submission.id() + ":" + submission.codeHash();
    }

    private record Candidates(List<Submission> items, boolean truncated) {
    }

    public record BatchResponse(TeacherSummaryView view, boolean accepted) {
    }
}
