package com.ojsystem.server.judge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.model.CaseResult;
import com.ojsystem.common.model.CaseResultStatus;
import com.ojsystem.common.model.JudgeRecord;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.Submission;
import com.ojsystem.common.model.User;
import com.ojsystem.server.dao.ProblemDao;
import com.ojsystem.server.dao.SubmissionDao;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.judge.sandbox.Sandbox;
import com.ojsystem.server.judge.sandbox.SandboxFactory;
import com.ojsystem.server.judge.sandbox.SandboxReadiness;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 六类判题结果与输出超限；沙箱未就绪时整类跳过。 */
class JudgeIT {

    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    private ConnectionProvider provider;
    private SubmissionDao submissionDao;
    private ProblemDao problemDao;
    private JudgeEngine engine;
    private User student;
    private SandboxReadiness readiness;

    @BeforeAll
    static void prepare() {
        TestDatabase.prepare();
    }

    @BeforeEach
    void setUp() {
        TestDatabase.clearData();
        provider = TestDatabase.provider();
        submissionDao = new SubmissionDao(provider);
        problemDao = new ProblemDao(provider);
        JudgeConfig config = JudgeConfig.fromEnvironment();
        readiness = new SandboxReadiness(config);
        SandboxReadiness.CheckResult check = readiness.check();
        Assumptions.assumeTrue(check.ready(), "沙箱未就绪，跳过实际执行：" + check.message());
        Sandbox sandbox = SandboxFactory.create(config, readiness);
        engine = new JudgeEngine(submissionDao, problemDao, sandbox, config);
        student = JudgeTestSupport.student(provider, "202600" + SEQUENCE.incrementAndGet());
    }

    @Test
    void acceptedWhenAllCasesPass() {
        Submission submission = run("""
                import java.util.Scanner;
                public class Main {
                  public static void main(String[] args) {
                    Scanner scanner = new Scanner(System.in);
                    System.out.println(scanner.nextInt() + scanner.nextInt());
                  }
                }
                """, List.of(new String[]{"1 2", "3"}, new String[]{"5 7", "12"}),
                1000, 256, "builtin:exact");

        assertEquals(JudgeStatus.ACCEPTED, submission.status());
        JudgeRecord record = submissionDao.findLatestJudgeRecord(submission.id()).orElseThrow();
        assertEquals(2, record.passedCases());
        List<CaseResult> cases = submissionDao.findCaseResults(record.id());
        assertEquals(2, cases.size());
        assertTrue(cases.stream().allMatch(item -> item.status() == CaseResultStatus.PASSED));
    }

    @Test
    void wrongAnswerStillRunsEveryCase() {
        Submission submission = run("""
                public class Main {
                  public static void main(String[] args) { System.out.println(0); }
                }
                """, List.of(new String[]{"1 2", "3"}, new String[]{"5 7", "12"}),
                1000, 256, "builtin:exact");

        assertEquals(JudgeStatus.WRONG_ANSWER, submission.status());
        JudgeRecord record = submissionDao.findLatestJudgeRecord(submission.id()).orElseThrow();
        assertEquals(0, record.passedCases());
        assertEquals(2, submissionDao.findCaseResults(record.id()).size());
    }

    @Test
    void compileErrorReturnsDiagnosticsAndNoCaseRows() {
        Submission submission = run("""
                public class Main {
                  public static void main(String[] args) { System.out.println(1) }
                }
                """, List.<String[]>of(new String[]{"", "1"}), 1000, 256, "builtin:exact");

        assertEquals(JudgeStatus.COMPILE_ERROR, submission.status());
        JudgeRecord record = submissionDao.findLatestJudgeRecord(submission.id()).orElseThrow();
        assertNotNull(record.errorCode());
        assertTrue(submissionDao.findCaseResults(record.id()).isEmpty());
    }

    @Test
    void infiniteLoopTimesOut() {
        Submission submission = run("""
                public class Main {
                  public static void main(String[] args) { while (true) { } }
                }
                """, List.<String[]>of(new String[]{"", "1"}), 1000, 256, "builtin:exact");

        assertEquals(JudgeStatus.TIME_LIMIT_EXCEEDED, submission.status());
        JudgeRecord record = submissionDao.findLatestJudgeRecord(submission.id()).orElseThrow();
        assertTrue(record.elapsedMs() >= 800 && record.elapsedMs() <= 3500,
                "实测耗时：" + record.elapsedMs());
        assertEquals("TIME_LIMIT_EXCEEDED", record.errorCode());
    }

    @Test
    void memoryHogHitsRssLimit() {
        Submission submission = run("""
                import java.util.ArrayList;
                import java.util.List;
                public class Main {
                  public static void main(String[] args) throws Exception {
                    List<byte[]> blocks = new ArrayList<>();
                    while (true) {
                      blocks.add(new byte[1024 * 1024]);
                      Thread.sleep(20);
                    }
                  }
                }
                """, List.<String[]>of(new String[]{"", "1"}), 3000, 64, "builtin:exact");

        assertEquals(JudgeStatus.MEMORY_LIMIT_EXCEEDED, submission.status());
        JudgeRecord record = submissionDao.findLatestJudgeRecord(submission.id()).orElseThrow();
        assertEquals("MEMORY_LIMIT_EXCEEDED", record.errorCode());
    }

    @Test
    void endlessOutputIsTruncated() {
        Submission submission = run("""
                public class Main {
                  public static void main(String[] args) {
                    while (true) { System.out.println("0123456789012345678901234567890123456789"); }
                  }
                }
                """, List.<String[]>of(new String[]{"", "1"}), 1000, 256, "builtin:exact");

        assertEquals(JudgeStatus.RUNTIME_ERROR, submission.status());
        JudgeRecord record = submissionDao.findLatestJudgeRecord(submission.id()).orElseThrow();
        assertEquals("OUTPUT_LIMIT", record.errorCode());
    }

    @Test
    void missingMainIsRuntimeErrorNotWrongAnswer() {
        Submission submission = run("""
                public class Main {
                  public static void main2(String[] args) { }
                }
                """, List.<String[]>of(new String[]{"", "1"}), 1000, 256, "builtin:exact");

        assertEquals(JudgeStatus.RUNTIME_ERROR, submission.status());
        JudgeRecord record = submissionDao.findLatestJudgeRecord(submission.id()).orElseThrow();
        assertEquals("NO_MAIN", record.errorCode());
    }

    @Test
    void floatToleranceCheckerAcceptsCloseValueAndRejectsFarValue() {
        Submission submission = run("""
                public class Main {
                  public static void main(String[] args) { System.out.println(1.0000001); }
                }
                """, List.of(new String[]{"", "1.0"}, new String[]{"", "2.0"}),
                1000, 256, "builtin:float:1e-6");

        assertEquals(JudgeStatus.WRONG_ANSWER, submission.status());
        JudgeRecord record = submissionDao.findLatestJudgeRecord(submission.id()).orElseThrow();
        List<CaseResult> cases = submissionDao.findCaseResults(record.id());
        assertEquals(CaseResultStatus.PASSED, cases.get(0).status());
        assertEquals(CaseResultStatus.FAILED, cases.get(1).status());
    }

    private Submission run(String code, List<String[]> cases, int timeLimitMs, int memoryLimitMb,
                           String checkerSource) {
        Problem problem = JudgeTestSupport.problem(provider, student.id(),
                "题目-" + SEQUENCE.incrementAndGet());
        ProblemVersion version = JudgeTestSupport.version(provider, problem.id(), student.id(),
                timeLimitMs, memoryLimitMb, checkerSource, cases);
        JudgeTestSupport.queuedSubmission(provider, student.id(), problem.id(), version.id(), code);
        Submission claimed = submissionDao.claimNextQueued(Instant.now()).orElseThrow();
        engine.judge(claimed);
        return submissionDao.findById(claimed.id()).orElseThrow();
    }
}
