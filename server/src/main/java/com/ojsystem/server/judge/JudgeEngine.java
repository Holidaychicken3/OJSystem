package com.ojsystem.server.judge;

import com.ojsystem.common.crypto.DataHashes;
import com.ojsystem.common.model.CaseResult;
import com.ojsystem.common.model.CaseResultStatus;
import com.ojsystem.common.model.JudgeRecord;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.Submission;
import com.ojsystem.common.model.TestCase;
import com.ojsystem.server.dao.ProblemDao;
import com.ojsystem.server.dao.SubmissionDao;
import com.ojsystem.server.judge.checker.Checker;
import com.ojsystem.server.judge.checker.CheckerFactory;
import com.ojsystem.server.judge.sandbox.Sandbox;
import com.ojsystem.server.judge.sandbox.SandboxResult;
import com.ojsystem.server.judge.sandbox.SandboxStatus;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 单份提交的判题引擎：编译一次、逐用例运行、校验、汇总并落库。
 *
 * <p>全部用例跑完（Q-13）；系统错误保留现场并最多重试 {@code maxRetries} 次。</p>
 */
public final class JudgeEngine {

    private static final Logger log = LoggerFactory.getLogger(JudgeEngine.class);
    private static final int ERROR_CODE_MAX_LENGTH = 32;
    private static final Set<String> NON_RETRYABLE = Set.of(
            "SANDBOX_NOT_READY", "CHECKER_FAILURE", "VERSION_NOT_FOUND", "NO_TEST_CASES",
            "DATA_HASH_MISMATCH");

    private final SubmissionDao submissionDao;
    private final ProblemDao problemDao;
    private final Sandbox sandbox;
    private final JudgeConfig config;

    public JudgeEngine(SubmissionDao submissionDao, ProblemDao problemDao,
                       Sandbox sandbox, JudgeConfig config) {
        this.submissionDao = submissionDao;
        this.problemDao = problemDao;
        this.sandbox = sandbox;
        this.config = config;
    }

    public void judge(Submission submission) {
        long submissionId = submission.id();
        long taskId = submissionId;
        Instant startedAt = Instant.now();
        Path workRoot = null;
        String stage = "LOAD";
        int caseNo = 0;
        int totalCases = 0;
        try {
            Optional<ProblemVersion> versionOptional = problemDao.findVersionById(submission.versionId());
            if (versionOptional.isEmpty()) {
                systemError(submissionId, submission.versionId(), "VERSION_NOT_FOUND", stage, caseNo,
                        totalCases, startedAt, "题目版本不存在：" + submission.versionId());
                return;
            }
            ProblemVersion version = versionOptional.get();
            List<TestCase> cases = problemDao.listTestCases(version.id());
            totalCases = cases.size();
            if (cases.isEmpty()) {
                systemError(submissionId, submission.versionId(), "NO_TEST_CASES", stage, caseNo,
                        totalCases, startedAt, "题目版本没有测试用例：" + version.id());
                return;
            }
            if (DataHashes.isSha256(version.dataHash())) {
                String actualHash = DataHashes.aggregate(cases);
                if (!actualHash.equals(version.dataHash())) {
                    systemError(submissionId, submission.versionId(), "DATA_HASH_MISMATCH", stage,
                            caseNo, totalCases, startedAt, "固化数据哈希与版本记录不一致");
                    return;
                }
            }
            int timeLimitMs = config.effectiveTimeLimit(version.timeLimitMs());
            int memoryLimitMb = config.effectiveMemoryLimit(version.memoryLimitMb());

            workRoot = Files.createTempDirectory("oj-judge-");
            stage = "COMPILE";
            SandboxResult compile = sandbox.compileSubmission(workRoot, submission.code(), taskId);
            if (compile.status() == SandboxStatus.SANDBOX_NOT_READY
                    || compile.status() == SandboxStatus.SYSTEM_ERROR) {
                systemError(submissionId, submission.versionId(), compile.reasonCode(), stage,
                        caseNo, totalCases, startedAt,
                        "编译阶段沙箱不可用：" + compile.stderrTail());
                return;
            }
            if (!compile.compiled()) {
                completeCompileError(submissionId, version, totalCases, compile, startedAt);
                return;
            }

            transition(submissionId, JudgeStatus.COMPILING, JudgeStatus.RUNNING);
            stage = "RUN";
            Checker checker = CheckerFactory.create(version.checkerSource(), sandbox);
            List<CaseResult> results = new ArrayList<>();
            boolean anySystemError = false;
            boolean anyTle = false;
            boolean anyMle = false;
            boolean anyRe = false;
            boolean anyWa = false;
            String errorCode = "NONE";

            for (TestCase testCase : cases) {
                caseNo = testCase.caseNo();
                SandboxResult run = sandbox.runCase(workRoot, caseNo, testCase.inputText(),
                        timeLimitMs, memoryLimitMb, taskId);
                if (run.status() == SandboxStatus.SANDBOX_NOT_READY
                        || run.status() == SandboxStatus.SYSTEM_ERROR) {
                    anySystemError = true;
                    errorCode = run.reasonCode() == null ? "SANDBOX_ERROR" : run.reasonCode();
                    results.add(new CaseResult(null, 0L, caseNo, CaseResultStatus.NOT_RUN, 0L,
                            null, null, trim(errorCode)));
                    break;
                }
                Checker.CheckOutcome outcome = null;
                if (run.status() == SandboxStatus.OK) {
                    outcome = checker.check(testCase, run.stdout(), workRoot, taskId);
                    if (outcome.systemError()) {
                        anySystemError = true;
                        errorCode = outcome.reasonCode();
                        results.add(new CaseResult(null, 0L, caseNo, CaseResultStatus.NOT_RUN, 0L,
                                null, null, trim(errorCode)));
                        break;
                    }
                }
                CaseResultStatus caseStatus;
                String reason;
                switch (run.status()) {
                    case OK -> {
                        if (outcome != null && outcome.passed()) {
                            caseStatus = CaseResultStatus.PASSED;
                            reason = "NONE";
                        } else {
                            caseStatus = CaseResultStatus.FAILED;
                            anyWa = true;
                            reason = "NONE";
                        }
                    }
                    case TIME_LIMIT_EXCEEDED -> {
                        caseStatus = CaseResultStatus.FAILED;
                        anyTle = true;
                        reason = "TIME_LIMIT_EXCEEDED";
                        errorCode = firstError(errorCode, reason);
                    }
                    case MEMORY_LIMIT_EXCEEDED -> {
                        caseStatus = CaseResultStatus.FAILED;
                        anyMle = true;
                        reason = "MEMORY_LIMIT_EXCEEDED";
                        errorCode = firstError(errorCode, reason);
                    }
                    default -> {
                        caseStatus = CaseResultStatus.FAILED;
                        anyRe = true;
                        reason = runtimeReason(run);
                        errorCode = firstError(errorCode, reason);
                    }
                }
                results.add(new CaseResult(null, 0L, caseNo, caseStatus, run.elapsedMs(),
                        run.heapPeakMb(), run.rssPeakMb(), trim(reason)));
            }

            if (anySystemError) {
                for (int index = results.size(); index < cases.size(); index++) {
                    results.add(new CaseResult(null, 0L, cases.get(index).caseNo(),
                            CaseResultStatus.NOT_RUN, 0L, null, null, "NOT_RUN"));
                }
            }

            JudgeStatus overall = overallStatus(anySystemError, anyMle, anyTle, anyRe, anyWa);
            stage = "JUDGING";
            if (overall == JudgeStatus.ACCEPTED || overall == JudgeStatus.WRONG_ANSWER) {
                transition(submissionId, JudgeStatus.RUNNING, JudgeStatus.JUDGING);
            } else {
                transition(submissionId, JudgeStatus.RUNNING, overall);
            }
            int passed = (int) results.stream()
                    .filter(result -> result.status() == CaseResultStatus.PASSED).count();
            JudgeRecord record = new JudgeRecord(null, submissionId, submission.versionId(), overall,
                    totalCases, passed, sumElapsed(results, compile.elapsedMs()),
                    maxHeap(results), maxRss(results),
                    overall == JudgeStatus.ACCEPTED ? "NONE" : trim(errorCode),
                    startedAt, null);
            submissionDao.saveJudgeResult(record, results, overall);
            log.info("Judge finished | submissionId={} | overall={} | passed={}/{} | elapsedMs={}",
                    submissionId, overall, passed, totalCases, record.elapsedMs());
        } catch (IllegalTransitionException e) {
            log.error("Illegal judge transition | submissionId={} | {}", submissionId, e.getMessage());
        } catch (Exception e) {
            log.error("Judge failed | submissionId={} | stage={} | case={}", submissionId, stage,
                    caseNo, e);
            systemError(submissionId, submission.versionId(), "INTERNAL_ERROR", stage, caseNo,
                    totalCases, startedAt, e.getClass().getSimpleName() + ": " + e.getMessage());
        } finally {
            deleteRecursively(workRoot);
        }
    }

    private void completeCompileError(long submissionId, ProblemVersion version, int totalCases,
                                      SandboxResult compile, Instant startedAt) {
        String diagnostic = compile.diagnostics().isEmpty()
                ? "COMPILE_ERROR" : compile.diagnostics().get(0);
        log.info("Compile error | submissionId={} | diagnostics={}", submissionId,
                compile.diagnostics());
        transition(submissionId, JudgeStatus.COMPILING, JudgeStatus.COMPILE_ERROR);
        JudgeRecord record = new JudgeRecord(null, submissionId, version.id(),
                JudgeStatus.COMPILE_ERROR, totalCases, 0, compile.elapsedMs(), null, null,
                trim(diagnostic), startedAt, null);
        submissionDao.saveJudgeResult(record, List.of(), JudgeStatus.COMPILE_ERROR);
    }

    private void systemError(long submissionId, long versionId, String errorCode, String stage,
                             int caseNo, int totalCases, Instant startedAt, String detail) {
        log.warn("Judge system error | submissionId={} | stage={} | case={} | code={} | detail={}",
                submissionId, stage, caseNo, errorCode, detail);
        Optional<Submission> current = submissionDao.findById(submissionId);
        if (current.isEmpty()) {
            return;
        }
        JudgeStatus status = current.get().status();
        if (JudgeStateMachine.isTerminal(status) || status == JudgeStatus.SYSTEM_ERROR) {
            log.warn("Skip system error overwrite | submissionId={} | status={}", submissionId,
                    status);
            return;
        }
        boolean marked = markSystemError(submissionId);
        JudgeRecord record = new JudgeRecord(null, submissionId, versionId, JudgeStatus.SYSTEM_ERROR,
                totalCases, 0, 0L, null, null, trim(errorCode == null ? "SYSTEM_ERROR" : errorCode),
                startedAt, null);
        try {
            submissionDao.saveJudgeResult(record, List.of(), JudgeStatus.SYSTEM_ERROR);
        } catch (RuntimeException e) {
            log.error("Failed to persist system error | submissionId={}", submissionId, e);
        }
        if (marked && isRetryable(errorCode)
                && submissionDao.countJudgeRecords(submissionId) < config.maxRetries()) {
            if (submissionDao.updateStatusIfCurrent(submissionId, JudgeStatus.SYSTEM_ERROR,
                    JudgeStatus.QUEUED, Instant.now())) {
                log.info("Judge re-queued after system error | submissionId={}", submissionId);
            }
        }
    }

    private boolean markSystemError(long submissionId) {
        for (JudgeStatus from : List.of(JudgeStatus.COMPILING, JudgeStatus.RUNNING,
                JudgeStatus.JUDGING, JudgeStatus.QUEUED)) {
            if (submissionDao.updateStatusIfCurrent(submissionId, from, JudgeStatus.SYSTEM_ERROR,
                    Instant.now())) {
                return true;
            }
        }
        return submissionDao.findById(submissionId)
                .map(submission -> submission.status() == JudgeStatus.SYSTEM_ERROR)
                .orElse(false);
    }

    private static boolean isRetryable(String errorCode) {
        return errorCode == null || !NON_RETRYABLE.contains(errorCode);
    }

    private void transition(long submissionId, JudgeStatus from, JudgeStatus to) {
        JudgeStateMachine.requireTransition(from, to);
        if (!submissionDao.updateStatusIfCurrent(submissionId, from, to, Instant.now())) {
            throw new IllegalStateException("状态更新冲突：" + from + " -> " + to);
        }
    }

    private static JudgeStatus overallStatus(boolean systemError, boolean memory, boolean timeout,
                                             boolean runtime, boolean wrong) {
        if (systemError) {
            return JudgeStatus.SYSTEM_ERROR;
        }
        if (memory) {
            return JudgeStatus.MEMORY_LIMIT_EXCEEDED;
        }
        if (timeout) {
            return JudgeStatus.TIME_LIMIT_EXCEEDED;
        }
        if (runtime) {
            return JudgeStatus.RUNTIME_ERROR;
        }
        return wrong ? JudgeStatus.WRONG_ANSWER : JudgeStatus.ACCEPTED;
    }

    private static long sumElapsed(List<CaseResult> results, long fallback) {
        if (results.isEmpty()) {
            return fallback;
        }
        return results.stream().mapToLong(CaseResult::elapsedMs).sum();
    }

    private static Integer maxHeap(List<CaseResult> results) {
        return results.stream().map(CaseResult::heapPeakMb).filter(value -> value != null)
                .max(Integer::compareTo).orElse(null);
    }

    private static Integer maxRss(List<CaseResult> results) {
        return results.stream().map(CaseResult::rssPeakMb).filter(value -> value != null)
                .max(Integer::compareTo).orElse(null);
    }

    /**
     * 运行异常的原因码：按 stderr 中的异常类型细分（FR-L-01.2），无法识别时保留原原因码。
     */
    private static String runtimeReason(SandboxResult run) {
        String stderr = run.stderrTail();
        if (stderr != null) {
            if (stderr.contains("NullPointerException")) {
                return "NULL_POINTER";
            }
            if (stderr.contains("ArrayIndexOutOfBoundsException")
                    || stderr.contains("StringIndexOutOfBoundsException")) {
                return "INDEX_OUT_OF_BOUNDS";
            }
            if (stderr.contains("ArithmeticException")) {
                return "ARITHMETIC";
            }
        }
        return run.reasonCode() == null ? "NON_ZERO_EXIT" : run.reasonCode();
    }

    private static String firstError(String current, String candidate) {
        return "NONE".equals(current) ? candidate : current;
    }

    private static String trim(String value) {
        if (value == null) {
            return null;
        }
        return value.length() <= ERROR_CODE_MAX_LENGTH
                ? value : value.substring(0, ERROR_CODE_MAX_LENGTH);
    }

    private static void deleteRecursively(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // 尽力清理
                }
            });
        } catch (IOException e) {
            log.warn("Judge work dir cleanup failed | path={}", root);
        }
    }
}
