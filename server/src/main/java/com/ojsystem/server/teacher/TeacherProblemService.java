package com.ojsystem.server.teacher;

import com.ojsystem.common.api.ErrorCode;
import com.ojsystem.common.api.ImportedCaseView;
import com.ojsystem.common.api.ImportCasesRequest;
import com.ojsystem.common.api.ImportResultView;
import com.ojsystem.common.api.LimitsRequest;
import com.ojsystem.common.api.ProblemUpsertRequest;
import com.ojsystem.common.api.ProblemView;
import com.ojsystem.common.api.PublishRequest;
import com.ojsystem.common.api.VersionView;
import com.ojsystem.common.crypto.DataHashes;
import com.ojsystem.common.model.Approval;
import com.ojsystem.common.model.ApprovalAction;
import com.ojsystem.common.model.DataSourceType;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemStatus;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.TestCase;
import com.ojsystem.common.model.VersionStatus;
import com.ojsystem.server.dao.ProblemDao;
import com.ojsystem.server.http.ApiException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** 教师题目、版本、限制、导入与发布（FR-T-01/02/03/06/10/11）。 */
public final class TeacherProblemService {

    private static final int DEFAULT_TIME_LIMIT_MS = 1000;
    private static final int DEFAULT_MEMORY_LIMIT_MB = 256;

    private final ProblemDao problemDao;
    private final TestCaseImportValidator importValidator;

    public TeacherProblemService(ProblemDao problemDao) {
        this.problemDao = problemDao;
        this.importValidator = new TestCaseImportValidator();
    }

    public ProblemView createProblem(long teacherId, ProblemUpsertRequest request) {
        ProblemUpsertRequest normalized = validateProblem(request);
        Problem created = problemDao.insert(new Problem(null, normalized.title(),
                normalized.statementMd(), normalized.inputSpec(), normalized.outputSpec(),
                normalized.sampleMd(), normalized.knowledgePoints(), normalized.difficulty(),
                ProblemStatus.DRAFT, null, teacherId, null, null));
        return view(created);
    }

    public ProblemView updateProblem(long teacherId, long problemId,
                                     ProblemUpsertRequest request) {
        Problem existing = TeacherAccess.requireProblem(problemDao, teacherId, problemId);
        ProblemUpsertRequest normalized = validateProblem(request);
        Problem updated = new Problem(existing.id(), normalized.title(),
                normalized.statementMd(), normalized.inputSpec(), normalized.outputSpec(),
                normalized.sampleMd(), normalized.knowledgePoints(), normalized.difficulty(),
                existing.status(), existing.currentVersionId(), existing.createdBy(),
                existing.createdAt(), Instant.now());
        if (!problemDao.update(updated)) {
            throw new ApiException(ErrorCode.TEACHER_PROBLEM_NOT_FOUND);
        }
        return view(updated);
    }

    public List<ProblemView> listProblems(long teacherId) {
        return problemDao.findByCreator(teacherId).stream().map(this::view).toList();
    }

    public ProblemView getProblem(long teacherId, long problemId) {
        return view(TeacherAccess.requireProblem(problemDao, teacherId, problemId));
    }

    /** 附带当前发布版本的版本号，供题目列表展示 v1、v2…… */
    private ProblemView view(Problem problem) {
        Integer versionNo = problem.currentVersionId() == null ? null
                : problemDao.findVersionById(problem.currentVersionId())
                        .map(ProblemVersion::versionNo).orElse(null);
        return TeacherViews.problem(problem, versionNo);
    }

    public VersionView createVersion(long teacherId, long problemId, DataSourceType dataSource) {
        TeacherAccess.requireProblem(problemDao, teacherId, problemId);
        if (dataSource == null) {
            throw new ApiException(ErrorCode.PROBLEM_FIELD_INVALID,
                    "数据来源必须为导入数据或程序生成");
        }
        List<ProblemVersion> versions = problemDao.listVersionsByProblem(problemId);
        boolean hasUnpublished = versions.stream()
                .anyMatch(version -> version.status() != VersionStatus.PUBLISHED);
        if (hasUnpublished) {
            throw new ApiException(ErrorCode.VERSION_DRAFT_EXISTS);
        }
        int nextNo = versions.stream().mapToInt(ProblemVersion::versionNo).max().orElse(0) + 1;
        ProblemVersion draft = new ProblemVersion(null, problemId, nextNo, dataSource, null, null,
                null, null, null, null, DEFAULT_TIME_LIMIT_MS, DEFAULT_MEMORY_LIMIT_MB, 0, null,
                null, VersionStatus.DRAFT, false, null, false, null, null, teacherId, null, null,
                null);
        return TeacherViews.version(problemDao.insertDraftVersion(draft));
    }

    public VersionView getVersion(long teacherId, long versionId) {
        return TeacherViews.version(
                TeacherAccess.requireVersion(problemDao, teacherId, versionId));
    }

    public List<VersionView> listVersions(long teacherId, long problemId) {
        TeacherAccess.requireProblem(problemDao, teacherId, problemId);
        return problemDao.listVersionsByProblem(problemId).stream()
                .map(TeacherViews::version).toList();
    }

    public VersionView updateLimits(long teacherId, long versionId, LimitsRequest request) {
        ProblemVersion version = TeacherAccess.requireVersion(problemDao, teacherId, versionId);
        TeacherAccess.requireDraft(version);
        if (request == null) {
            throw new ApiException(ErrorCode.LIMIT_INVALID);
        }
        int timeLimit = requireRange(request.timeLimitMs(), 1, 10_000, "时间限制（毫秒）");
        int memoryLimit = requireRange(request.memoryLimitMb(), 16, 1024, "内存限制（兆字节）");

        ProblemVersion updated;
        if (version.dataSource() == DataSourceType.IMPORTED) {
            if (request.caseCount() != null || request.randomSeed() != null) {
                throw new ApiException(ErrorCode.LIMIT_INVALID,
                        "导入模式不允许设置 caseCount 与 randomSeed");
            }
            updated = version.withLimits(timeLimit, memoryLimit, version.caseCount(), null);
        } else {
            int caseCount = requireRange(request.caseCount(), 1, TestCaseImportValidator.MAX_CASES,
                    "用例数量");
            if (request.randomSeed() == null) {
                throw new ApiException(ErrorCode.LIMIT_INVALID, "随机种子不能为空");
            }
            boolean dataChanged = caseCount != version.caseCount()
                    || !request.randomSeed().equals(version.randomSeed());
            if (dataChanged) {
                problemDao.replaceTestCases(versionId, List.of(), 0);
            }
            updated = version.withLimits(timeLimit, memoryLimit, caseCount,
                    request.randomSeed());
        }
        updated = updated.withCheck(false, null, false, null).withFrozen(null, null,
                VersionStatus.DRAFT);
        if (!problemDao.updateVersion(updated)) {
            throw new ApiException(ErrorCode.VERSION_STATE_INVALID);
        }
        return TeacherViews.version(problemDao.findVersionById(versionId)
                .orElseThrow(() -> new ApiException(ErrorCode.TEACHER_VERSION_NOT_FOUND)));
    }

    public ImportResultView importCases(long teacherId, long versionId,
                                        ImportCasesRequest request) {
        ProblemVersion version = TeacherAccess.requireVersion(problemDao, teacherId, versionId);
        TeacherAccess.requireDraft(version);
        if (version.dataSource() != DataSourceType.IMPORTED) {
            throw new ApiException(ErrorCode.VERSION_STATE_INVALID,
                    "只有导入模式可以导入输入输出对");
        }
        List<TestCase> cases;
        try {
            cases = importValidator.validate(request == null ? null : request.files());
        } catch (ImportValidationException e) {
            throw new ApiException(ErrorCode.IMPORT_VALIDATION_FAILED, e.getMessage());
        }
        problemDao.replaceTestCases(versionId, cases, cases.size());
        problemDao.resetChecks(versionId);
        List<ImportedCaseView> views = new ArrayList<>();
        for (TestCase testCase : cases) {
            views.add(new ImportedCaseView(testCase.caseNo(),
                    bytes(testCase.inputText()), bytes(testCase.expectedOutput()),
                    testCase.inputHash(), testCase.expectedHash()));
        }
        return new ImportResultView(cases.size(), versionId, views);
    }

    public List<ImportedCaseView> listCases(long teacherId, long versionId) {
        TeacherAccess.requireVersion(problemDao, teacherId, versionId);
        return problemDao.listTestCases(versionId).stream()
                .map(testCase -> new ImportedCaseView(testCase.caseNo(),
                        bytes(testCase.inputText()), bytes(testCase.expectedOutput()),
                        testCase.inputHash(), testCase.expectedHash()))
                .toList();
    }

    public VersionView reopen(long teacherId, long versionId) {
        ProblemVersion version = TeacherAccess.requireVersion(problemDao, teacherId, versionId);
        if (version.status() != VersionStatus.CHECKED) {
            throw new ApiException(ErrorCode.VERSION_STATE_INVALID);
        }
        if (!problemDao.reopenVersion(versionId)) {
            throw new ApiException(ErrorCode.VERSION_STATE_INVALID);
        }
        return TeacherViews.version(problemDao.findVersionById(versionId)
                .orElseThrow(() -> new ApiException(ErrorCode.TEACHER_VERSION_NOT_FOUND)));
    }

    public VersionView publish(long teacherId, long versionId, PublishRequest request) {
        ProblemVersion version = TeacherAccess.requireVersion(problemDao, teacherId, versionId);
        if (request == null || !request.confirmed()) {
            throw new ApiException(ErrorCode.CONFIRM_REQUIRED);
        }
        List<String> failed = precheckFailures(version);
        if (!failed.isEmpty()) {
            throw new ApiException(ErrorCode.PRECHECK_FAILED, String.join("、", failed));
        }

        List<TestCase> cases = problemDao.listTestCases(versionId);
        String actualHash = DataHashes.aggregate(cases);
        if (!actualHash.equals(version.dataHash())) {
            throw new ApiException(ErrorCode.PRECHECK_FAILED, "数据哈希不一致");
        }

        Instant now = Instant.now();
        Approval approval = new Approval(null, ApprovalAction.PROBLEM_PUBLISH, "PROBLEM",
                version.problemId(), version.versionNo(), teacherId, now, "APPROVED",
                "教师已确认数据与参考解正确");
        problemDao.publishDraftVersion(versionId, version.problemId(), teacherId, now, approval);
        return TeacherViews.version(problemDao.findVersionById(versionId)
                .orElseThrow(() -> new ApiException(ErrorCode.TEACHER_VERSION_NOT_FOUND)));
    }

    private List<String> precheckFailures(ProblemVersion version) {
        List<String> failed = new ArrayList<>();
        if (version.status() != VersionStatus.CHECKED) {
            failed.add("status");
        }
        List<TestCase> cases = problemDao.listTestCases(version.id());
        if (cases.isEmpty() || cases.size() != version.caseCount()) {
            failed.add("case_count");
        }
        if (!version.checkerCheckPassed()
                && version.dataSource() != DataSourceType.GENERATED) {
            failed.add("checker_check");
        }
        if (version.dataSource() == DataSourceType.GENERATED && !version.healthCheckPassed()) {
            failed.add("health_check");
        }
        if (!DataHashes.isSha256(version.dataHash())) {
            failed.add("data_hash");
        }
        return failed;
    }

    private static ProblemUpsertRequest validateProblem(ProblemUpsertRequest request) {
        if (request == null) {
            throw new ApiException(ErrorCode.PROBLEM_FIELD_INVALID, "请求体不能为空");
        }
        String title = request.title() == null ? "" : request.title().trim();
        if (title.isEmpty()) {
            throw new ApiException(ErrorCode.PROBLEM_FIELD_INVALID, "标题不能为空");
        }
        if (title.length() > 100) {
            throw new ApiException(ErrorCode.PROBLEM_FIELD_INVALID, "标题不能超过 100 个字符");
        }
        requireText(request.statementMd(), "题面");
        requireText(request.inputSpec(), "输入说明");
        requireText(request.outputSpec(), "输出说明");
        requireText(request.sampleMd(), "样例");
        String knowledge = request.knowledgePoints() == null
                ? "" : request.knowledgePoints().trim();
        if (knowledge.length() > 255) {
            throw new ApiException(ErrorCode.PROBLEM_FIELD_INVALID,
                    "知识点总长度不能超过 255 个字符");
        }
        String difficulty = request.difficulty() == null
                ? "" : request.difficulty().trim().toUpperCase(java.util.Locale.ROOT);
        if (!java.util.Set.of("EASY", "MEDIUM", "HARD").contains(difficulty)) {
            throw new ApiException(ErrorCode.PROBLEM_FIELD_INVALID,
                    "难度必须为简单、中等或困难之一");
        }
        return new ProblemUpsertRequest(title, request.statementMd(), request.inputSpec(),
                request.outputSpec(), request.sampleMd(), knowledge, difficulty);
    }

    private static void requireText(String value, String label) {
        if (value == null || value.isBlank()) {
            throw new ApiException(ErrorCode.PROBLEM_FIELD_INVALID, label + "不能为空");
        }
    }

    private static int requireRange(Integer value, int min, int max, String label) {
        if (value == null) {
            throw new ApiException(ErrorCode.LIMIT_INVALID, label + "不能为空");
        }
        if (value < min || value > max) {
            throw new ApiException(ErrorCode.LIMIT_INVALID,
                    label + "必须在 " + min + "~" + max + " 之间");
        }
        return value;
    }

    private static int bytes(String text) {
        return text == null ? 0 : text.getBytes(StandardCharsets.UTF_8).length;
    }
}
