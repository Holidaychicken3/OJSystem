package com.ojsystem.server.judge.sandbox;

import com.ojsystem.server.judge.JudgeConfig;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 进程级沙箱：编译一次源码、运行一个用例或一个校验器。
 *
 * <p>隔离手段为独立 JRE 副本 + 防火墙出站阻断 + 进程级限制；文件系统只做到一次性临时目录
 * 与只读工作目录（best-effort），局限见 docs/sandbox-adversarial-report.md。</p>
 */
public final class ProcessSandbox implements Sandbox {

    private static final Logger log = LoggerFactory.getLogger(ProcessSandbox.class);
    private static final int CHECKER_TIME_LIMIT_MS = 5000;
    private static final int CHECKER_MEMORY_LIMIT_MB = 256;

    private final JudgeConfig config;
    private final SandboxReadiness readiness;
    private final AtomicLong sequence = new AtomicLong();

    public ProcessSandbox(JudgeConfig config, SandboxReadiness readiness) {
        this.config = config;
        this.readiness = readiness;
    }

    @Override
    public SandboxReadiness readiness() {
        return readiness;
    }

    @Override
    public SandboxResult compileSubmission(Path workRoot, String source, long taskId) {
        try {
            Path srcDir = workRoot.resolve("src");
            Files.createDirectories(srcDir);
            Path sourceFile = srcDir.resolve("Main.java");
            Files.writeString(sourceFile, source == null ? "" : source, StandardCharsets.UTF_8);
            return compileJava(workRoot, sourceFile, workRoot.resolve("classes"), taskId);
        } catch (IOException e) {
            return SandboxResult.systemError("写入源码失败：" + e.getMessage());
        }
    }

    @Override
    public SandboxResult compileChecker(Path workRoot, String source, long taskId) {
        try {
            Path srcDir = workRoot.resolve("checker-src");
            Files.createDirectories(srcDir);
            Path sourceFile = srcDir.resolve("Checker.java");
            Files.writeString(sourceFile, source == null ? "" : source, StandardCharsets.UTF_8);
            return compileJava(workRoot, sourceFile, workRoot.resolve("checker-classes"), taskId);
        } catch (IOException e) {
            return SandboxResult.systemError("写入校验器源码失败：" + e.getMessage());
        }
    }

    @Override
    public SandboxResult runCase(Path workRoot, int caseNo, String input, int timeLimitMs,
                                 int memoryLimitMb, long taskId) {
        Path caseRoot = workRoot.resolve("case-" + caseNo);
        try {
            Files.createDirectories(caseRoot);
            Path inputFile = caseRoot.resolve("input.txt");
            Files.writeString(inputFile, input == null ? "" : input, StandardCharsets.UTF_8);
            return runSandboxProgram(workRoot.resolve("classes"), "Main", List.of(), caseRoot,
                    inputFile, timeLimitMs, memoryLimitMb, config.outputLimitBytes(), taskId,
                    "case-" + caseNo);
        } catch (IOException e) {
            return SandboxResult.systemError("准备用例目录失败：" + e.getMessage());
        } finally {
            deleteRecursively(caseRoot);
        }
    }

    @Override
    public SandboxResult runChecker(Path workRoot, int caseNo, String input, String userOutput,
                                    String expectedOutput, long taskId) {
        Path caseRoot = workRoot.resolve("checker-case-" + caseNo);
        try {
            Files.createDirectories(caseRoot);
            Path inputFile = caseRoot.resolve("input.txt");
            Path userFile = caseRoot.resolve("user.out");
            Path expectedFile = caseRoot.resolve("expected.out");
            Files.writeString(inputFile, input == null ? "" : input, StandardCharsets.UTF_8);
            Files.writeString(userFile, userOutput == null ? "" : userOutput, StandardCharsets.UTF_8);
            Files.writeString(expectedFile, expectedOutput == null ? "" : expectedOutput,
                    StandardCharsets.UTF_8);
            return runSandboxProgram(workRoot.resolve("checker-classes"), "Checker",
                    List.of(inputFile.toAbsolutePath().toString(),
                            userFile.toAbsolutePath().toString(),
                            expectedFile.toAbsolutePath().toString()),
                    caseRoot, null, CHECKER_TIME_LIMIT_MS, CHECKER_MEMORY_LIMIT_MB,
                    config.outputLimitBytes(), taskId, "checker-" + caseNo);
        } catch (IOException e) {
            return SandboxResult.systemError("准备校验器目录失败：" + e.getMessage());
        } finally {
            deleteRecursively(caseRoot);
        }
    }

    @Override
    public SandboxResult compileProgram(Path workRoot, String role, String fileName, String source,
                                        long taskId) {
        String safe = safeRole(role);
        try {
            Path srcDir = workRoot.resolve(safe + "-src");
            Files.createDirectories(srcDir);
            Path sourceFile = srcDir.resolve(fileName);
            Files.writeString(sourceFile, source == null ? "" : source, StandardCharsets.UTF_8);
            return compileJava(workRoot, sourceFile, workRoot.resolve(safe + "-classes"), taskId);
        } catch (IOException e) {
            return SandboxResult.systemError("写入脚本源码失败：" + e.getMessage());
        }
    }

    @Override
    public SandboxResult runProgram(Path workRoot, String role, String mainClass,
                                    List<String> args, String stdin, int timeLimitMs,
                                    int memoryLimitMb, int outputLimitBytes, long taskId) {
        String safe = safeRole(role);
        Path caseRoot = workRoot.resolve(safe + "-case-" + sequence.incrementAndGet());
        try {
            Files.createDirectories(caseRoot);
            Path inputFile = null;
            if (stdin != null) {
                inputFile = caseRoot.resolve("input.txt");
                Files.writeString(inputFile, stdin, StandardCharsets.UTF_8);
            }
            return runSandboxProgram(workRoot.resolve(safe + "-classes"), mainClass, args, caseRoot,
                    inputFile, timeLimitMs, memoryLimitMb, outputLimitBytes, taskId,
                    safe + "-" + taskId);
        } catch (IOException e) {
            return SandboxResult.systemError("准备脚本运行目录失败：" + e.getMessage());
        } finally {
            deleteRecursively(caseRoot);
        }
    }

    @Override
    public SandboxResult runGenerator(Path workRoot, String mainClass, List<String> args,
                                      Path outputDir, int timeLimitMs, int memoryLimitMb,
                                      int outputLimitBytes, long taskId) {
        try {
            Files.createDirectories(outputDir);
            return runSandboxProgram(workRoot.resolve("generator-classes"), mainClass, args,
                    outputDir, null, timeLimitMs, memoryLimitMb, outputLimitBytes, taskId,
                    "generator-" + sequence.incrementAndGet());
        } catch (IOException e) {
            return SandboxResult.systemError("准备生成器运行目录失败：" + e.getMessage());
        }
    }

    private static String safeRole(String role) {
        if (role == null || !role.matches("[a-z]+")) {
            throw new IllegalArgumentException("非法脚本角色：" + role);
        }
        return role;
    }

    private SandboxResult compileJava(Path workRoot, Path sourceFile, Path classesDir, long taskId) {
        Path javac = readiness.javac();
        if (javac == null) {
            return SandboxResult.systemError("javac 不可用：" + config.jdkHome());
        }
        try {
            Files.createDirectories(classesDir);
            List<String> command = List.of(javac.toString(), "-proc:none", "-encoding", "UTF-8",
                    "--release", "17", "-d", classesDir.toString(), sourceFile.toString());
            ProcessBuilder builder = new ProcessBuilder(command).directory(workRoot.toFile())
                    .redirectErrorStream(true);
            long startNanos = System.nanoTime();
            Process process = builder.start();
            OutputCollector collector = new OutputCollector(process.getInputStream(),
                    config.stderrLimitBytes(), nativeCharset());
            collector.start();
            boolean finished = process.waitFor(config.compileTimeout().toMillis(),
                    TimeUnit.MILLISECONDS);
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
            if (!finished) {
                killTree(process);
                collector.await(1000);
                return new SandboxResult(SandboxStatus.COMPILE_ERROR, -1, elapsedMs, null, null,
                        "", "", false, collector.tail(2048), collector.tail(2048),
                        "COMPILE_TIMEOUT", firstLines(collector.text(), 50));
            }
            collector.await(2000);
            int exit = process.exitValue();
            if (exit == 0) {
                log.debug("Compile succeeded | taskId={} | elapsedMs={}", taskId, elapsedMs);
                return new SandboxResult(SandboxStatus.COMPILED, 0, elapsedMs, null, null,
                        "", "", false, "", "", "NONE", List.of());
            }
            String output = collector.text();
            log.info("Compile failed | taskId={} | exit={} | first={}", taskId, exit,
                    firstLines(output, 1));
            return new SandboxResult(SandboxStatus.COMPILE_ERROR, exit, elapsedMs, null, null,
                    "", "", false, collector.tail(2048), collector.tail(2048),
                    "COMPILE_ERROR", firstLines(output, 50));
        } catch (IOException e) {
            return SandboxResult.systemError("启动 javac 失败：" + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return SandboxResult.systemError("编译被中断");
        }
    }

    private SandboxResult runSandboxProgram(Path classesDir, String mainClass, List<String> args,
                                            Path caseRoot, Path inputFile, int timeLimitMs,
                                            int memoryLimitMb, int outputLimitBytes, long taskId,
                                            String tag) {
        SandboxReadiness.CheckResult ready = readiness.check();
        if (!ready.ready()) {
            log.warn("Sandbox not ready | taskId={} | {}", taskId, ready.message());
            return SandboxResult.notReady(ready.message());
        }
        Path run = caseRoot.resolve("run");
        Path tmp = caseRoot.resolve("tmp");
        OutputCollector stdout = null;
        OutputCollector stderr = null;
        RssSampler sampler = null;
        Process process = null;
        boolean runReadOnly = false;
        boolean classesReadOnly = false;
        try {
            Files.createDirectories(run);
            Files.createDirectories(tmp);
            runReadOnly = applyReadOnly(run);
            classesReadOnly = applyReadOnly(classesDir);

            List<String> command = new ArrayList<>();
            command.add(config.sandboxJava().toString());
            // -Xmx 不得低于 RSS 上限；取 2 倍，确保先触发 RSS 超限而不是堆 OOM（Q-06）
            int heapLimitMb = Math.max(memoryLimitMb, Math.min(memoryLimitMb * 2, 2048));
            command.add("-Xmx" + heapLimitMb + "m");
            command.add("-Xss1m");
            // 相对路径避免 -Xlog 把盘符冒号误判为输出分隔符
            command.add("-Xlog:gc:file=../tmp/gc.log:uptime");
            command.add("-Djava.io.tmpdir=" + tmp.toAbsolutePath());
            command.add("-Dfile.encoding=UTF-8");
            command.add("-cp");
            command.add(classesDir.toAbsolutePath().toString());
            command.add(mainClass);
            command.addAll(args);

            ProcessBuilder builder = new ProcessBuilder(command).directory(run.toFile());
            builder.redirectErrorStream(false);
            if (inputFile != null) {
                builder.redirectInput(ProcessBuilder.Redirect.from(inputFile.toFile()));
            }
            Map<String, String> environment = builder.environment();
            environment.clear();
            String systemRoot = System.getenv().getOrDefault("SystemRoot", "C:\\Windows");
            environment.put("SystemRoot", systemRoot);
            environment.put("WINDIR", systemRoot);
            environment.put("TEMP", tmp.toAbsolutePath().toString());
            environment.put("TMP", tmp.toAbsolutePath().toString());
            environment.put("PATH", config.sandboxJre().resolve("bin").toString());

            long startNanos = System.nanoTime();
            process = builder.start();
            if (inputFile == null) {
                try {
                    process.getOutputStream().close();
                } catch (IOException ignored) {
                    // 已关闭
                }
            }
            stdout = new OutputCollector(process.getInputStream(), outputLimitBytes);
            stderr = new OutputCollector(process.getErrorStream(), config.stderrLimitBytes(),
                    nativeCharset());
            stdout.start();
            stderr.start();
            sampler = new RssSampler(process, memoryLimitMb, config.maxProcesses(),
                    Duration.ofMillis(200));
            sampler.start();

            boolean timedOut = false;
            while (true) {
                if (process.waitFor(50, TimeUnit.MILLISECONDS)) {
                    break;
                }
                long elapsed = (System.nanoTime() - startNanos) / 1_000_000;
                if (elapsed >= timeLimitMs) {
                    timedOut = true;
                    break;
                }
                if (stdout.exceeded() || sampler.memoryExceeded() || sampler.processExceeded()) {
                    break;
                }
            }
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
            boolean outputExceeded = stdout.exceeded();
            boolean memoryExceeded = sampler.memoryExceeded();
            boolean processExceeded = sampler.processExceeded();

            killTree(process);
            stdout.await(2000);
            stderr.await(2000);
            sampler.close();

            int exitCode = process.isAlive() ? -1 : process.exitValue();
            Integer heapPeak = GcLog.parsePeakMb(tmp.resolve("gc.log"));
            Integer rssPeak = sampler.peakMb();
            String stderrText = stderr.text();

            SandboxStatus status;
            String reason;
            if (timedOut) {
                status = SandboxStatus.TIME_LIMIT_EXCEEDED;
                reason = "TIME_LIMIT_EXCEEDED";
            } else if (memoryExceeded) {
                status = SandboxStatus.MEMORY_LIMIT_EXCEEDED;
                reason = "MEMORY_LIMIT_EXCEEDED";
            } else if (outputExceeded) {
                status = SandboxStatus.RUNTIME_ERROR;
                reason = "OUTPUT_LIMIT";
            } else if (processExceeded) {
                status = SandboxStatus.RUNTIME_ERROR;
                reason = "PROCESS_LIMIT";
            } else if (exitCode == 0) {
                status = SandboxStatus.OK;
                reason = "NONE";
            } else {
                status = SandboxStatus.RUNTIME_ERROR;
                reason = classifyRuntimeError(stderrText);
            }

            log.info("Sandbox run finished | taskId={} | stage={} | status={} | reason={}"
                            + " | elapsedMs={} | rssMb={} | heapMb={} | maxDesc={} | stderr={}",
                    taskId, tag, status, reason, elapsedMs, rssPeak, heapPeak,
                    sampler.maxDescendants(), stderr.tail(300));
            return new SandboxResult(status, exitCode, elapsedMs, heapPeak, rssPeak,
                    stdout.text(), stdout.hash(), outputExceeded, stdout.tail(2048),
                    stderr.tail(2048), reason, List.of());
        } catch (IOException e) {
            return SandboxResult.systemError("启动沙箱进程失败：" + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return SandboxResult.systemError("沙箱执行被中断");
        } finally {
            if (process != null) {
                killTree(process);
            }
            if (sampler != null) {
                sampler.close();
            }
            if (runReadOnly) {
                removeReadOnly(run);
            }
            if (classesReadOnly) {
                removeReadOnly(classesDir);
            }
        }
    }

    private static String classifyRuntimeError(String stderr) {
        return SandboxErrorClassifier.classifyRuntimeError(stderr);
    }

    private boolean applyReadOnly(Path dir) {
        if (!isWindows()) {
            return false;
        }
        String user = System.getProperty("user.name");
        if (user == null || user.isBlank()) {
            return false;
        }
        boolean ok = runIcacls(dir, "/deny", user + ":(W)");
        if (!ok) {
            log.debug("Could not set read-only ACL | dir={}", dir);
        }
        return ok;
    }

    private void removeReadOnly(Path dir) {
        String user = System.getProperty("user.name");
        if (user == null || user.isBlank()) {
            return;
        }
        runIcacls(dir, "/remove:d", user);
    }

    private boolean runIcacls(Path dir, String mode, String principal) {
        try {
            Process process = new ProcessBuilder("icacls", dir.toString(), mode, principal)
                    .redirectErrorStream(true).start();
            boolean finished = process.waitFor(5, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return false;
            }
            return process.exitValue() == 0;
        } catch (IOException e) {
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static void killTree(Process process) {
        if (process == null) {
            return;
        }
        try {
            process.descendants().forEach(ProcessHandle::destroyForcibly);
        } catch (RuntimeException ignored) {
            // 进程可能已退出
        }
        process.destroyForcibly();
        try {
            process.waitFor(1, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void deleteRecursively(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        for (int attempt = 0; attempt < 3; attempt++) {
            try (Stream<Path> walk = Files.walk(root)) {
                walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                        // 下一轮重试
                    }
                });
            } catch (IOException ignored) {
                // 下一轮重试
            }
            if (!Files.exists(root)) {
                return;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        log.warn("Sandbox work dir cleanup failed | path={}", root);
    }

    private static List<String> firstLines(String text, int limit) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return text.lines().limit(limit).toList();
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }

    /** JDK 启动器与 javac 的诊断按系统本地编码输出（中文 Windows 为 GBK）。 */
    private static Charset nativeCharset() {
        for (String key : new String[]{"native.encoding", "sun.jnu.encoding"}) {
            String name = System.getProperty(key);
            if (name != null && !name.isBlank()) {
                try {
                    return Charset.forName(name);
                } catch (RuntimeException ignored) {
                    // 尝试下一个
                }
            }
        }
        return Charset.defaultCharset();
    }
}
