package com.ojsystem.server.judge.sandbox;

import com.ojsystem.server.judge.JudgeConfig;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 容器级沙箱（D-007）：编译、运行与校验器都在 Docker 容器内完成。
 *
 * <p>隔离由内核提供：{@code --network none} 禁网、只读根文件系统、只读挂载工作目录、
 * cgroup 内存与 pids 限额、单 CPU。判定依据为容器退出码、OOMKilled 标志与容器运行区间，
 * 宿主进程只负责计时与在超时/超输出时 {@code docker kill}。</p>
 */
public final class ContainerSandbox implements Sandbox {

    private static final Logger log = LoggerFactory.getLogger(ContainerSandbox.class);
    private static final int CHECKER_TIME_LIMIT_MS = 5000;
    private static final int CHECKER_MEMORY_LIMIT_MB = 256;
    private static final int CHECKER_PIDS_LIMIT = 128;
    private static final int COMPILE_MEMORY_MB = 768;
    private static final int COMPILE_PIDS_LIMIT = 256;
    private static final int TMPFS_SIZE_MB = 64;
    private static final Duration KILL_TIMEOUT = Duration.ofSeconds(10);
    private static final Duration COMMAND_TIMEOUT = Duration.ofSeconds(10);

    private final JudgeConfig config;
    private final SandboxReadiness readiness;
    private final AtomicLong sequence = new AtomicLong();

    public ContainerSandbox(JudgeConfig config, SandboxReadiness readiness) {
        this.config = config;
        this.readiness = readiness;
    }

    @Override
    public SandboxReadiness readiness() {
        return readiness;
    }

    @Override
    public SandboxResult compileSubmission(Path workRoot, String source, long taskId) {
        return writeAndCompile(workRoot, "src", "Main.java", "classes", source, taskId);
    }

    @Override
    public SandboxResult compileChecker(Path workRoot, String source, long taskId) {
        return writeAndCompile(workRoot, "checker-src", "Checker.java", "checker-classes", source,
                taskId);
    }

    @Override
    public SandboxResult runCase(Path workRoot, int caseNo, String input, int timeLimitMs,
                                 int memoryLimitMb, long taskId) {
        Path caseRoot = workRoot.resolve("case-" + caseNo);
        try {
            Path logs = caseRoot.resolve("logs");
            Files.createDirectories(logs);
            Path inputFile = caseRoot.resolve("input.txt");
            Files.writeString(inputFile, input == null ? "" : input, StandardCharsets.UTF_8);
            return runSandboxProgram(workRoot, "classes", "Main", List.of(), inputFile, logs,
                    config.containerPidsLimit(), timeLimitMs, memoryLimitMb,
                    config.outputLimitBytes(), taskId, "case-" + caseNo, "/tmp", true);
        } catch (IOException e) {
            return SandboxResult.systemError("准备用例目录失败：" + e.getMessage());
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
            Files.writeString(userFile, userOutput == null ? "" : userOutput,
                    StandardCharsets.UTF_8);
            Files.writeString(expectedFile, expectedOutput == null ? "" : expectedOutput,
                    StandardCharsets.UTF_8);
            String base = "/work/checker-case-" + caseNo;
            return runSandboxProgram(workRoot, "checker-classes", "Checker",
                    List.of(base + "/input.txt", base + "/user.out", base + "/expected.out"),
                    null, null, CHECKER_PIDS_LIMIT, CHECKER_TIME_LIMIT_MS,
                    CHECKER_MEMORY_LIMIT_MB, config.outputLimitBytes(), taskId,
                    "checker-" + caseNo, "/tmp", true);
        } catch (IOException e) {
            return SandboxResult.systemError("准备校验器目录失败：" + e.getMessage());
        }
    }

    @Override
    public SandboxResult compileProgram(Path workRoot, String role, String fileName, String source,
                                        long taskId) {
        String safe = safeRole(role);
        return writeAndCompile(workRoot, safe + "-src", fileName, safe + "-classes", source,
                taskId);
    }

    @Override
    public SandboxResult runProgram(Path workRoot, String role, String mainClass,
                                    List<String> args, String stdin, int timeLimitMs,
                                    int memoryLimitMb, int outputLimitBytes, long taskId) {
        String safe = safeRole(role);
        Path caseRoot = workRoot.resolve(safe + "-case-" + sequence.incrementAndGet());
        try {
            Path logs = caseRoot.resolve("logs");
            Files.createDirectories(logs);
            Path inputFile = null;
            if (stdin != null) {
                inputFile = caseRoot.resolve("input.txt");
                Files.writeString(inputFile, stdin, StandardCharsets.UTF_8);
            }
            return runSandboxProgram(workRoot, safe + "-classes", mainClass, args, inputFile, logs,
                    config.containerPidsLimit(), timeLimitMs, memoryLimitMb, outputLimitBytes,
                    taskId, safe + "-" + taskId, "/tmp", true);
        } catch (IOException e) {
            return SandboxResult.systemError("准备脚本运行目录失败：" + e.getMessage());
        }
    }

    @Override
    public SandboxResult runGenerator(Path workRoot, String mainClass, List<String> args,
                                      Path outputDir, int timeLimitMs, int memoryLimitMb,
                                      int outputLimitBytes, long taskId) {
        try {
            Files.createDirectories(outputDir);
            Path root = workRoot.toAbsolutePath().normalize();
            Path output = outputDir.toAbsolutePath().normalize();
            if (!output.startsWith(root)) {
                return SandboxResult.systemError("生成器输出目录不在工作目录内");
            }
            String relative = root.relativize(output).toString().replace('\\', '/');
            String containerWorkDir = relative.isEmpty() ? "/work" : "/work/" + relative;
            return runSandboxProgram(workRoot, "generator-classes", mainClass, args, null, null,
                    config.containerPidsLimit(), timeLimitMs, memoryLimitMb, outputLimitBytes,
                    taskId, "generator-" + sequence.incrementAndGet(), containerWorkDir, false);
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

    private SandboxResult writeAndCompile(Path workRoot, String srcDirName, String fileName,
                                          String classesDirName, String source, long taskId) {
        try {
            Path srcDir = workRoot.resolve(srcDirName);
            Files.createDirectories(srcDir);
            Files.writeString(srcDir.resolve(fileName), source == null ? "" : source,
                    StandardCharsets.UTF_8);
            Files.createDirectories(workRoot.resolve(classesDirName));
            return compile(workRoot, srcDirName + "/" + fileName, classesDirName, taskId);
        } catch (IOException e) {
            return SandboxResult.systemError("写入源码失败：" + e.getMessage());
        }
    }

    private SandboxResult compile(Path workRoot, String sourceRel, String classesRel, long taskId) {
        String name = newContainerName("compile", taskId);
        Process process = null;
        OutputCollector output = null;
        boolean timedOut;
        long startNanos = System.nanoTime();
        try {
            List<String> command = baseCommand(name, COMPILE_MEMORY_MB, COMPILE_PIDS_LIMIT,
                    workRoot, null, false, false, "/tmp");
            command.add("javac");
            command.add("-proc:none");
            command.add("-encoding");
            command.add("UTF-8");
            command.add("-J-Duser.language=en");
            command.add("-J-Duser.country=US");
            command.add("-J-Djava.io.tmpdir=/tmp");
            command.add("-d");
            command.add("/work/" + classesRel);
            command.add("/work/" + sourceRel);

            process = new ProcessBuilder(command).redirectErrorStream(true).start();
            process.getOutputStream().close();
            output = new OutputCollector(process.getInputStream(), config.stderrLimitBytes(),
                    StandardCharsets.UTF_8);
            output.start();

            long limitMs = config.compileTimeout().toMillis() + config.containerStartupGraceMs();
            timedOut = !process.waitFor(limitMs, TimeUnit.MILLISECONDS);
            if (timedOut) {
                killContainer(name);
                waitForExit(process);
            }
            output.await(2000);
            long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000;
            ContainerState state = inspect(name);
            String text = output.text();

            if (timedOut) {
                log.info("Container compile timeout | taskId={} | elapsedMs={}", taskId, elapsedMs);
                return new SandboxResult(SandboxStatus.COMPILE_ERROR, -1, elapsedMs, null, null,
                        "", "", false, output.tail(2048), output.tail(2048), "COMPILE_TIMEOUT",
                        firstLines(text, 50));
            }
            if (state == null) {
                return SandboxResult.systemError("容器编译未启动：" + output.tail(2048));
            }
            if (state.exitCode() == 0) {
                log.debug("Container compile succeeded | taskId={} | elapsedMs={}", taskId,
                        elapsedMs);
                return new SandboxResult(SandboxStatus.COMPILED, 0, elapsedMs, null, null,
                        "", "", false, "", "", "NONE", List.of());
            }
            log.info("Container compile failed | taskId={} | exit={} | first={}", taskId,
                    state.exitCode(), firstLines(text, 1));
            return new SandboxResult(SandboxStatus.COMPILE_ERROR, state.exitCode(), elapsedMs, null,
                    null, "", "", false, output.tail(2048), output.tail(2048), "COMPILE_ERROR",
                    firstLines(text, 50));
        } catch (IOException e) {
            return SandboxResult.systemError("启动容器编译失败：" + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return SandboxResult.systemError("容器编译被中断");
        } finally {
            if (process != null && process.isAlive()) {
                killContainer(name);
                waitForExit(process);
            }
            dockerRemove(name);
        }
    }

    private SandboxResult runSandboxProgram(Path workRoot, String classesRel, String mainClass,
                                            List<String> args, Path inputFile, Path logDir,
                                            int pidsLimit, int timeLimitMs, int memoryLimitMb,
                                            int outputLimitBytes, long taskId, String tag,
                                            String containerWorkDir, boolean readOnlyWork) {
        SandboxReadiness.CheckResult ready = readiness.check();
        if (!ready.ready()) {
            log.warn("Sandbox not ready | taskId={} | {}", taskId, ready.message());
            return SandboxResult.notReady(ready.message());
        }
        String name = newContainerName("run", taskId);
        Process process = null;
        OutputCollector stdout = null;
        OutputCollector stderr = null;
        boolean timedOut = false;
        long startNanos = System.nanoTime();
        try {
            int containerMemoryMb = memoryLimitMb + config.containerOverheadMb();
            List<String> command = baseCommand(name, containerMemoryMb, pidsLimit, workRoot, logDir,
                    readOnlyWork, true, containerWorkDir);
            command.add("java");
            command.add("-Xms8m");
            command.add("-Xmx" + memoryLimitMb + "m");
            command.add("-Xss1m");
            if (logDir != null) {
                command.add("-Xlog:gc:file=/logs/gc.log:uptime");
            }
            command.add("-Djava.io.tmpdir=/tmp");
            command.add("-Dfile.encoding=UTF-8");
            command.add("-cp");
            command.add("/work/" + classesRel);
            command.add(mainClass);
            command.addAll(args);

            ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(false);
            if (inputFile != null) {
                builder.redirectInput(ProcessBuilder.Redirect.from(inputFile.toFile()));
            }
            process = builder.start();
            if (inputFile == null) {
                process.getOutputStream().close();
            }
            stdout = new OutputCollector(process.getInputStream(), outputLimitBytes);
            stderr = new OutputCollector(process.getErrorStream(), config.stderrLimitBytes(),
                    StandardCharsets.UTF_8);
            stdout.start();
            stderr.start();

            long hostLimitMs = timeLimitMs + config.containerStartupGraceMs();
            while (true) {
                if (process.waitFor(50, TimeUnit.MILLISECONDS)) {
                    break;
                }
                long elapsed = (System.nanoTime() - startNanos) / 1_000_000;
                if (elapsed >= hostLimitMs) {
                    timedOut = true;
                    break;
                }
                if (stdout.exceeded()) {
                    break;
                }
            }
            boolean outputExceeded = stdout.exceeded();
            if (timedOut || outputExceeded || process.isAlive()) {
                killContainer(name);
                waitForExit(process);
            }
            stdout.await(2000);
            stderr.await(2000);
            long hostElapsedMs = (System.nanoTime() - startNanos) / 1_000_000;

            ContainerState state = inspect(name);
            String stdoutText = stdout.text();
            String stderrText = stderr.text();
            if (state == null && !timedOut) {
                return SandboxResult.systemError("容器未启动：" + stderr.tail(2048));
            }
            int exitCode = state != null ? state.exitCode() : -1;
            long elapsedMs = state != null && state.durationMs() != null
                    ? state.durationMs() : hostElapsedMs;
            Integer heapPeak = logDir == null ? null : GcLog.parsePeakMb(logDir.resolve("gc.log"));

            SandboxStatus status;
            String reason;
            if (timedOut) {
                status = SandboxStatus.TIME_LIMIT_EXCEEDED;
                reason = "TIME_LIMIT_EXCEEDED";
            } else if (state != null && state.oomKilled()) {
                status = SandboxStatus.MEMORY_LIMIT_EXCEEDED;
                reason = "MEMORY_LIMIT_EXCEEDED";
            } else if (outputExceeded) {
                status = SandboxStatus.RUNTIME_ERROR;
                reason = "OUTPUT_LIMIT";
            } else if (SandboxErrorClassifier.processLimitExceeded(stderrText)) {
                status = SandboxStatus.RUNTIME_ERROR;
                reason = "PROCESS_LIMIT";
            } else if (stderrText.contains("java.lang.OutOfMemoryError")) {
                // 容器内存 = 堆上限 + 运行开销，堆达到上限即为内存超限
                status = SandboxStatus.MEMORY_LIMIT_EXCEEDED;
                reason = "MEMORY_LIMIT_EXCEEDED";
            } else if (exitCode == 0) {
                status = SandboxStatus.OK;
                reason = "NONE";
            } else {
                status = SandboxStatus.RUNTIME_ERROR;
                reason = SandboxErrorClassifier.classifyRuntimeError(stderrText);
            }

            log.info("Container run finished | taskId={} | stage={} | status={} | reason={}"
                            + " | elapsedMs={} | exit={} | oom={} | heapMb={} | stderr={}",
                    taskId, tag, status, reason, elapsedMs, exitCode,
                    state != null && state.oomKilled(), heapPeak, stderr.tail(300));
            return new SandboxResult(status, exitCode, elapsedMs, heapPeak, null, stdoutText,
                    stdout.hash(), outputExceeded, stdout.tail(2048), stderr.tail(2048), reason,
                    List.of());
        } catch (IOException e) {
            return SandboxResult.systemError("启动沙箱容器失败：" + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return SandboxResult.systemError("沙箱容器执行被中断");
        } finally {
            if (process != null && process.isAlive()) {
                killContainer(name);
                waitForExit(process);
            }
            dockerRemove(name);
        }
    }

    private List<String> baseCommand(String name, int memoryMb, int pidsLimit, Path workRoot,
                                     Path logDir, boolean readOnlyWork, boolean attachStdin,
                                     String containerWorkDir) {
        List<String> command = new ArrayList<>();
        command.add(config.dockerCommand());
        command.add("run");
        command.add("--name");
        command.add(name);
        command.add("--network");
        command.add("none");
        command.add("--memory");
        command.add(memoryMb + "m");
        command.add("--memory-swap");
        command.add(memoryMb + "m");
        command.add("--pids-limit");
        command.add(Integer.toString(pidsLimit));
        command.add("--cpus");
        command.add("1");
        command.add("--read-only");
        command.add("--tmpfs");
        command.add("/tmp:rw,size=" + TMPFS_SIZE_MB + "m");
        command.add("--env");
        command.add("LANG=C.UTF-8");
        command.add("--env");
        command.add("LC_ALL=C.UTF-8");
        command.add("-v");
        command.add(hostPath(workRoot) + ":/work:" + (readOnlyWork ? "ro" : "rw"));
        if (logDir != null) {
            command.add("-v");
            command.add(hostPath(logDir) + ":/logs:rw");
        }
        command.add("-w");
        command.add(containerWorkDir);
        if (attachStdin) {
            command.add("-i");
        }
        command.add(config.containerImage());
        return command;
    }

    private String newContainerName(String kind, long taskId) {
        return "ojs-" + kind + "-" + taskId + "-" + sequence.incrementAndGet();
    }

    private void killContainer(String name) {
        CommandResult result = runCommand(List.of(config.dockerCommand(), "kill", name),
                KILL_TIMEOUT);
        if (result.exitCode() != 0) {
            log.debug("docker kill returned {} | name={} | {}", result.exitCode(), name,
                    result.output());
        }
    }

    private void dockerRemove(String name) {
        runCommand(List.of(config.dockerCommand(), "rm", "-f", name), COMMAND_TIMEOUT);
    }

    private ContainerState inspect(String name) {
        CommandResult result = runCommand(List.of(config.dockerCommand(), "inspect", "--format",
                "{{.State.Status}}|{{.State.ExitCode}}|{{.State.OOMKilled}}"
                        + "|{{.State.StartedAt}}|{{.State.FinishedAt}}", name), COMMAND_TIMEOUT);
        if (result.exitCode() != 0) {
            return null;
        }
        String[] parts = result.output().split("\\|", -1);
        if (parts.length < 5) {
            return null;
        }
        try {
            int exitCode = Integer.parseInt(parts[1].trim());
            boolean oomKilled = Boolean.parseBoolean(parts[2].trim());
            return new ContainerState(exitCode, oomKilled, durationMs(parts[3].trim(),
                    parts[4].trim()));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Long durationMs(String startedAt, String finishedAt) {
        try {
            Instant start = Instant.parse(startedAt);
            Instant finish = Instant.parse(finishedAt);
            if (finish.isAfter(start)) {
                return Duration.between(start, finish).toMillis();
            }
            return null;
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private CommandResult runCommand(List<String> command, Duration timeout) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8).trim();
            if (!process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS)) {
                process.destroyForcibly();
                return new CommandResult(-1, "timeout");
            }
            return new CommandResult(process.exitValue(), output);
        } catch (IOException e) {
            return new CommandResult(-1, e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new CommandResult(-1, "interrupted");
        }
    }

    private static void waitForExit(Process process) {
        try {
            if (!process.waitFor(10, TimeUnit.SECONDS)) {
                process.destroyForcibly();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String hostPath(Path path) {
        return path.toAbsolutePath().toString().replace('\\', '/');
    }

    private static List<String> firstLines(String text, int limit) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return text.lines().limit(limit).toList();
    }

    private record ContainerState(int exitCode, boolean oomKilled, Long durationMs) {
    }

    private record CommandResult(int exitCode, String output) {
    }
}
