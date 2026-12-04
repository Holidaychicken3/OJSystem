package com.ojsystem.server.judge.sandbox;

import com.ojsystem.server.judge.JudgeConfig;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 沙箱就绪校验（FR-J-03.3）：独立 JRE、javac、Windows 防火墙出站阻断规则。
 *
 * <p>任一项缺失都返回未就绪，调用方不得启动学生进程。结果按配置缓存，避免每次用例都调
 * PowerShell。</p>
 */
public final class SandboxReadiness {

    private static final Logger log = LoggerFactory.getLogger(SandboxReadiness.class);

    private final JudgeConfig config;
    private volatile CheckResult cached;
    private volatile long cachedAtNanos;

    public SandboxReadiness(JudgeConfig config) {
        this.config = config;
    }

    public record CheckResult(boolean ready, String message) {
        public static CheckResult ok() {
            return new CheckResult(true, "SANDBOX_READY");
        }

        public static CheckResult notReady(String message) {
            return new CheckResult(false, message);
        }
    }

    public CheckResult check() {
        long cacheNanos = config.readinessCache().toNanos();
        CheckResult current = cached;
        if (current != null && cacheNanos > 0
                && System.nanoTime() - cachedAtNanos < cacheNanos) {
            return current;
        }
        CheckResult result = performCheck();
        cached = result;
        cachedAtNanos = System.nanoTime();
        return result;
    }

    public void invalidate() {
        cached = null;
    }

    public Path javaExe() {
        return config.sandboxJava();
    }

    public Path javac() {
        return config.javac();
    }

    /** 容器后端是否可用（Docker 守护进程与判题镜像均就绪）。 */
    public boolean containerBackend() {
        return config.containerBackend();
    }

    private CheckResult performCheck() {
        if (config.containerBackend()) {
            return checkContainer();
        }
        Path java = config.sandboxJava();
        if (!Files.isRegularFile(java)) {
            return CheckResult.notReady("SANDBOX_NOT_READY:missing-java:" + java);
        }
        Path javac = config.javac();
        if (javac == null || !Files.isRegularFile(javac)) {
            return CheckResult.notReady("SANDBOX_NOT_READY:missing-javac:" + config.jdkHome());
        }
        if (!config.requireNetworkBlock()) {
            return CheckResult.ok();
        }
        return checkFirewallRule(java);
    }

    private CheckResult checkContainer() {
        CommandResult docker = run(List.of(config.dockerCommand(), "version", "--format",
                "{{.Server.Version}}"), Duration.ofSeconds(10));
        if (docker == null) {
            return CheckResult.notReady("SANDBOX_NOT_READY:docker-unavailable");
        }
        if (docker.exitCode() != 0) {
            log.warn("Docker daemon check failed | output={}", truncate(docker.output()));
            return CheckResult.notReady("SANDBOX_NOT_READY:docker-daemon-down:"
                    + truncate(docker.output()));
        }
        CommandResult image = run(List.of(config.dockerCommand(), "image", "inspect",
                config.containerImage(), "--format", "{{.Id}}"), Duration.ofSeconds(10));
        if (image == null || image.exitCode() != 0) {
            String output = image == null ? "timeout" : truncate(image.output());
            log.warn("Container image check failed | image={} | output={}",
                    config.containerImage(), output);
            return CheckResult.notReady("SANDBOX_NOT_READY:missing-image:"
                    + config.containerImage());
        }
        return CheckResult.ok();
    }

    private static CommandResult run(List<String> command, Duration timeout) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8);
            boolean finished = process.waitFor(timeout.toMillis(), TimeUnit.MILLISECONDS);
            if (!finished) {
                process.destroyForcibly();
                return null;
            }
            return new CommandResult(process.exitValue(), output.trim());
        } catch (IOException e) {
            return new CommandResult(-1, e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    private record CommandResult(int exitCode, String output) {
    }

    private CheckResult checkFirewallRule(Path java) {
        String rule = quote(config.firewallRule());
        String program = quote(java.toAbsolutePath().toString());
        String script = "$r = Get-NetFirewallRule -DisplayName '" + rule
                + "' -ErrorAction SilentlyContinue;"
                + " if (-not $r) { exit 1 };"
                + " $p = @($r | Get-NetFirewallApplicationFilter).Program;"
                + " if ($p -contains '" + program + "') { exit 0 } else { exit 2 }";
        List<String> command = List.of("powershell", "-NoProfile", "-NonInteractive",
                "-ExecutionPolicy", "Bypass", "-Command", script);
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String output = new String(process.getInputStream().readAllBytes(),
                    StandardCharsets.UTF_8);
            boolean finished = process.waitFor(10, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return CheckResult.notReady("SANDBOX_NOT_READY:firewall-check-timeout");
            }
            int exit = process.exitValue();
            if (exit == 0) {
                return CheckResult.ok();
            }
            log.warn("Sandbox firewall rule check failed | rule={} | exit={} | output={}",
                    config.firewallRule(), exit, truncate(output));
            return CheckResult.notReady(exit == 1
                    ? "SANDBOX_NOT_READY:missing-firewall-rule:" + config.firewallRule()
                    : "SANDBOX_NOT_READY:firewall-rule-program-mismatch:" + java);
        } catch (IOException e) {
            return CheckResult.notReady("SANDBOX_NOT_READY:firewall-check-error:" + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return CheckResult.notReady("SANDBOX_NOT_READY:firewall-check-interrupted");
        }
    }

    private static String quote(String value) {
        return value.replace("'", "''");
    }

    private static String truncate(String value) {
        return value == null || value.length() <= 300 ? value : value.substring(0, 300);
    }

    /** 缓存有效期，供测试断言使用。 */
    public Duration cacheDuration() {
        return config.readinessCache();
    }
}
