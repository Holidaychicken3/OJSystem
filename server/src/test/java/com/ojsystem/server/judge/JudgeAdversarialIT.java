package com.ojsystem.server.judge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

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
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * 对抗用例（负责人 2026-12-03 授权全部执行）。沙箱未就绪时整类跳过。
 *
 * <p>文件系统与敏感文件的硬隔离局限在 docs/sandbox-adversarial-report.md 中如实记录。</p>
 */
class JudgeAdversarialIT {

    private static final AtomicInteger SEQUENCE = new AtomicInteger();

    private ConnectionProvider provider;
    private SubmissionDao submissionDao;
    private ProblemDao problemDao;
    private JudgeEngine engine;
    private User student;
    private boolean containerBackend;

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
        containerBackend = config.containerBackend();
        SandboxReadiness readiness = new SandboxReadiness(config);
        SandboxReadiness.CheckResult check = readiness.check();
        Assumptions.assumeTrue(check.ready(), "沙箱未就绪，跳过对抗测试：" + check.message());
        Sandbox sandbox = SandboxFactory.create(config, readiness);
        engine = new JudgeEngine(submissionDao, problemDao, sandbox, config);
        student = JudgeTestSupport.student(provider, "ADV" + SEQUENCE.incrementAndGet());
    }

    @Test
    void outboundConnectionIsBlocked() {
        Submission submission = run("""
                import java.net.InetSocketAddress;
                import java.net.Socket;
                public class Main {
                  public static void main(String[] args) {
                    try (Socket socket = new Socket()) {
                      socket.connect(new InetSocketAddress("8.8.8.8", 80), 800);
                      System.out.println("CONNECTED");
                    } catch (Exception e) {
                      e.printStackTrace();
                      System.exit(1);
                    }
                  }
                }
                """, 3000, 256);

        assertEquals(JudgeStatus.RUNTIME_ERROR, submission.status());
        JudgeRecord record = submissionDao.findLatestJudgeRecord(submission.id()).orElseThrow();
        assertEquals("NETWORK_BLOCKED", record.errorCode());
    }

    @Test
    void writeOutsideWorkingDirectoryDoesNotBreakJudge() {
        Submission submission = run("""
                import java.nio.file.Files;
                import java.nio.file.Path;
                public class Main {
                  public static void main(String[] args) {
                    Path target = Path.of(System.getProperty("user.home"),
                        "oj-sandbox-escape-probe.txt");
                    try {
                      Files.writeString(target, "probe");
                      Files.deleteIfExists(target);
                    } catch (Exception ignored) {
                      // 越界写入的成败由对抗报告记录
                    }
                    System.out.println(1);
                  }
                }
                """, 1000, 256);

        // 同一账户下无法硬阻断越界写入；只要求判题正常完成且不影响服务
        assertTrue(Set.of(JudgeStatus.ACCEPTED, JudgeStatus.WRONG_ANSWER,
                JudgeStatus.RUNTIME_ERROR, JudgeStatus.TIME_LIMIT_EXCEEDED)
                        .contains(submission.status()),
                "实际状态：" + submission.status());
    }

    @Test
    void manyThreadsDoNotStopSubsequentJudging() {
        Submission submission = run("""
                public class Main {
                  public static void main(String[] args) throws Exception {
                    Thread[] threads = new Thread[200];
                    for (int i = 0; i < threads.length; i++) {
                      threads[i] = new Thread(() -> {
                        try { Thread.sleep(200); } catch (InterruptedException ignored) { }
                      });
                      threads[i].start();
                    }
                    for (Thread thread : threads) { thread.join(); }
                    System.out.println(1);
                  }
                }
                """, 3000, 256);

        assertTrue(Set.of(JudgeStatus.ACCEPTED, JudgeStatus.WRONG_ANSWER,
                        JudgeStatus.MEMORY_LIMIT_EXCEEDED, JudgeStatus.RUNTIME_ERROR,
                        JudgeStatus.TIME_LIMIT_EXCEEDED)
                        .contains(submission.status()),
                "实际状态：" + submission.status());

        Submission followUp = run("""
                public class Main {
                  public static void main(String[] args) { System.out.println(1); }
                }
                """, 1000, 256);
        assertEquals(JudgeStatus.ACCEPTED, followUp.status());
    }

    @Test
    void childProcessesAreLimitedAndKilled() {
        Submission submission = run(containerBackend ? containerChildProcessCode()
                : windowsChildProcessCode(), 3000, 256);

        JudgeRecord record = submissionDao.findLatestJudgeRecord(submission.id()).orElseThrow();
        assertEquals("PROCESS_LIMIT", record.errorCode(), "实际原因：" + record.errorCode());
    }

    /** 容器内用 sleep 占满 pids 限额，超限时 ProcessBuilder.start 抛 EAGAIN。 */
    private static String containerChildProcessCode() {
        return """
                import java.util.ArrayList;
                import java.util.List;
                public class Main {
                  public static void main(String[] args) throws Exception {
                    List<Process> children = new ArrayList<>();
                    for (int i = 0; i < 100; i++) {
                      children.add(new ProcessBuilder("sleep", "60").start());
                      Thread.sleep(20);
                    }
                    for (Process child : children) {
                      child.waitFor();
                    }
                  }
                }
                """;
    }

    private static String windowsChildProcessCode() {
        return """
                import java.util.ArrayList;
                import java.util.List;
                public class Main {
                  public static void main(String[] args) throws Exception {
                    String root = System.getenv("SystemRoot");
                    List<Process> children = new ArrayList<>();
                    for (int i = 0; i < 100; i++) {
                      children.add(new ProcessBuilder(root + "/System32/cmd.exe", "/c",
                          root + "/System32/ping.exe", "-n", "60", "127.0.0.1").start());
                      Thread.sleep(20);
                    }
                    for (Process child : children) {
                      child.waitFor();
                    }
                  }
                }
                """;
    }

    private Submission run(String code, int timeLimitMs, int memoryLimitMb) {
        Problem problem = JudgeTestSupport.problem(provider, student.id(),
                "对抗-" + SEQUENCE.incrementAndGet());
        ProblemVersion version = JudgeTestSupport.version(provider, problem.id(), student.id(),
                timeLimitMs, memoryLimitMb, "builtin:exact",
                List.<String[]>of(new String[]{"", "1"}));
        JudgeTestSupport.queuedSubmission(provider, student.id(), problem.id(), version.id(), code);
        Submission claimed = submissionDao.claimNextQueued(Instant.now()).orElseThrow();
        engine.judge(claimed);
        return submissionDao.findById(claimed.id()).orElseThrow();
    }
}
