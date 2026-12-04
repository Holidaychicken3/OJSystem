package com.ojsystem.server.judge;

import com.ojsystem.common.api.ErrorCode;
import com.ojsystem.common.api.StudentSubmissionPage;
import com.ojsystem.common.api.SubmitResponse;
import com.ojsystem.common.api.SubmissionResultResponse;
import com.ojsystem.common.model.CaseResult;
import com.ojsystem.common.model.JudgeRecord;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.Submission;
import com.ojsystem.server.dao.ProblemDao;
import com.ojsystem.server.dao.SubmissionDao;
import com.ojsystem.server.http.ApiException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 提交入队与结果查询（FR-J-01、FR-J-08；FR-S-05 的服务端校验）。
 *
 * <p>本类只写 {@code QUEUED}，判题状态由 JudgeWorker 单点写入（FR-J-07.5）。</p>
 */
public final class SubmissionService {

    public static final int MAX_CODE_BYTES = 128 * 1024;
    public static final int PAGE_SIZE = 20;
    private static final Pattern PACKAGE_DECLARATION =
            Pattern.compile("(?m)^\\s*package\\s+[\\w.]+\\s*;");

    private final SubmissionDao submissionDao;
    private final ProblemDao problemDao;
    private final Clock clock;

    public SubmissionService(SubmissionDao submissionDao, ProblemDao problemDao, Clock clock) {
        this.submissionDao = submissionDao;
        this.problemDao = problemDao;
        this.clock = clock;
    }

    public SubmitResponse submit(long studentId, long problemId, String code) {
        validateCode(code);
        Problem problem = problemDao.findById(problemId)
                .orElseThrow(() -> new ApiException(ErrorCode.PROBLEM_NOT_FOUND));
        if (problem.currentVersionId() == null) {
            throw new ApiException(ErrorCode.PROBLEM_NOT_FOUND, "题目尚未发布可用版本");
        }
        ProblemVersion version = problemDao.findVersionById(problem.currentVersionId())
                .orElseThrow(() -> new ApiException(ErrorCode.PROBLEM_NOT_FOUND, "题目版本不存在"));

        String codeHash = sha256(code);
        Instant since = clock.instant().minusSeconds(10);
        Optional<Submission> duplicate = submissionDao.findRecentDuplicate(studentId, problemId,
                codeHash, since);
        if (duplicate.isPresent()) {
            throw new ApiException(ErrorCode.SUBMIT_DUPLICATE,
                    "该代码已提交，提交编号：" + duplicate.get().id());
        }

        Submission created = submissionDao.insert(new Submission(null, studentId, problemId,
                version.id(), code, codeHash, "java", JudgeStatus.CREATED, null, null));
        if (!submissionDao.updateStatusIfCurrent(created.id(), JudgeStatus.CREATED,
                JudgeStatus.QUEUED, clock.instant())) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
        }
        return new SubmitResponse(created.id(), JudgeStatus.QUEUED.name());
    }

    /** 本人提交历史，固定每页 20 条（FR-S-08）。 */
    public StudentSubmissionPage history(long studentId, Long problemId, int page) {
        if (page < 1) {
            throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST, "页码必须从 1 开始");
        }
        int offset = (page - 1) * PAGE_SIZE;
        long total = submissionDao.countByStudent(studentId, problemId);
        return new StudentSubmissionPage(page, PAGE_SIZE, total,
                submissionDao.listHistory(studentId, problemId, PAGE_SIZE, offset));
    }

    public SubmissionResultResponse result(long studentId, long submissionId) {        Submission submission = submissionDao.findById(submissionId)
                .filter(item -> item.studentId() == studentId)
                .orElseThrow(() -> new ApiException(ErrorCode.SUBMISSION_NOT_FOUND));
        Optional<JudgeRecord> latest = submissionDao.findLatestJudgeRecord(submissionId);
        if (latest.isEmpty()) {
            return new SubmissionResultResponse(submissionId, submission.status().name(),
                    null, null, null, null, null, null, null, List.of());
        }
        JudgeRecord record = latest.get();
        List<SubmissionResultResponse.CaseView> cases = submissionDao
                .findCaseResults(record.id()).stream()
                .map(SubmissionService::toView)
                .toList();
        String compileMessage = record.overallStatus() == JudgeStatus.COMPILE_ERROR
                ? record.errorCode() : null;
        return new SubmissionResultResponse(submissionId, submission.status().name(),
                record.elapsedMs(), record.heapPeakMb(), record.rssPeakMb(), record.errorCode(),
                record.totalCases(), record.passedCases(), compileMessage, cases);
    }

    private static SubmissionResultResponse.CaseView toView(CaseResult result) {
        return new SubmissionResultResponse.CaseView(result.caseNo(), result.status().name(),
                result.elapsedMs(), result.heapPeakMb(), result.rssPeakMb(), result.reasonCode());
    }

    private static void validateCode(String code) {
        if (code == null || code.isBlank()) {
            throw new ApiException(ErrorCode.SUBMIT_EMPTY_CODE);
        }
        int bytes = code.getBytes(StandardCharsets.UTF_8).length;
        if (bytes > MAX_CODE_BYTES) {
            throw new ApiException(ErrorCode.SUBMIT_TOO_LARGE,
                    "代码大小 " + bytes + " 字节，超过上限 " + MAX_CODE_BYTES + " 字节");
        }
        if (code.indexOf('\0') >= 0) {
            throw new ApiException(ErrorCode.SUBMIT_INVALID_SOURCE, "仅接受 Java 源文件");
        }
        if (PACKAGE_DECLARATION.matcher(code).find()) {
            throw new ApiException(ErrorCode.SUBMIT_INVALID_SOURCE,
                    "本题仅接受单文件、无 package 声明的 Java 源码");
        }
    }

    private static String sha256(String code) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(code.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }
}
