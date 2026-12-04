package com.ojsystem.server.judge;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;

/**
 * 判题配置。默认值与 S4 闸门确认一致：并发 2、超时 1000 ms、RSS 256 MB、输出 1 MB。
 *
 * <p>题目版本内的 time_limit_ms / memory_limit_mb 优先（FR-J-04.5），
 * 这里只提供兜底值与合法性夹取。</p>
 */
public record JudgeConfig(
        int concurrency,
        int defaultTimeLimitMs,
        int defaultMemoryLimitMb,
        int outputLimitBytes,
        int stderrLimitBytes,
        Duration compileTimeout,
        int maxProcesses,
        Path sandboxJre,
        Path jdkHome,
        String firewallRule,
        boolean requireNetworkBlock,
        int maxRetries,
        Duration pollInterval,
        Duration readinessCache,
        boolean workerEnabled,
        String backend,
        String containerImage,
        String dockerCommand,
        int containerPidsLimit,
        int containerOverheadMb,
        int containerStartupGraceMs) {

    public static JudgeConfig fromEnvironment() {
        Path defaultJre = Path.of(System.getProperty("user.home"), ".ojsystem", "sandbox-jre");
        Path jdkHome = Path.of(System.getenv().getOrDefault("JAVA_HOME",
                System.getProperty("java.home")));
        return new JudgeConfig(
                clamp(intEnv("OJS_JUDGE_CONCURRENCY", 2), 1, 16),
                clamp(intEnv("OJS_JUDGE_TIME_LIMIT_MS", 1000), 1, 10_000),
                clamp(intEnv("OJS_JUDGE_MEMORY_LIMIT_MB", 256), 16, 1024),
                clamp(intEnv("OJS_JUDGE_OUTPUT_LIMIT_BYTES", 1_048_576), 1024, 16 * 1_048_576),
                clamp(intEnv("OJS_JUDGE_STDERR_LIMIT_BYTES", 65_536), 1024, 1_048_576),
                Duration.ofSeconds(clamp(intEnv("OJS_JUDGE_COMPILE_TIMEOUT_SECONDS", 10), 1, 120)),
                clamp(intEnv("OJS_JUDGE_MAX_PROCESSES", 8), 0, 128),
                pathEnv("OJS_JUDGE_SANDBOX_JRE", defaultJre),
                jdkHome,
                env("OJS_JUDGE_FIREWALL_RULE", "OJS-SANDBOX-OUTBOUND"),
                boolEnv("OJS_JUDGE_REQUIRE_NETWORK_BLOCK", true),
                clamp(intEnv("OJS_JUDGE_MAX_RETRIES", 3), 1, 10),
                Duration.ofMillis(clamp(intEnv("OJS_JUDGE_POLL_INTERVAL_MS", 200), 50, 10_000)),
                Duration.ofSeconds(clamp(intEnv("OJS_JUDGE_READINESS_CACHE_SECONDS", 60), 0, 600)),
                boolEnv("OJS_JUDGE_WORKER_ENABLED", true),
                backendEnv("OJS_JUDGE_BACKEND", "container"),
                env("OJS_JUDGE_CONTAINER_IMAGE", "eclipse-temurin:17-jdk"),
                env("OJS_JUDGE_DOCKER_COMMAND", "docker"),
                clamp(intEnv("OJS_JUDGE_CONTAINER_PIDS_LIMIT", 64), 8, 1024),
                clamp(intEnv("OJS_JUDGE_CONTAINER_OVERHEAD_MB", 128), 32, 1024),
                clamp(intEnv("OJS_JUDGE_CONTAINER_STARTUP_GRACE_MS", 2000), 200, 10_000));
    }

    /** 容器后端：编译与运行都在 Docker 容器内完成（D-007）。 */
    public boolean containerBackend() {
        return "container".equalsIgnoreCase(backend);
    }

    public Path sandboxJava() {
        return sandboxJre.resolve("bin").resolve("java.exe");
    }

    /** 编译用 javac；找不到返回 null。 */
    public Path javac() {
        Path candidate = jdkHome.resolve("bin").resolve("javac.exe");
        return Files.isRegularFile(candidate) ? candidate : null;
    }

    public int effectiveTimeLimit(int versionValue) {
        return clamp(versionValue > 0 ? versionValue : defaultTimeLimitMs, 1, 10_000);
    }

    public int effectiveMemoryLimit(int versionValue) {
        return clamp(versionValue > 0 ? versionValue : defaultMemoryLimitMb, 16, 1024);
    }

    private static String backendEnv(String name, String defaultValue) {
        String value = env(name, defaultValue).toLowerCase();
        return "container".equals(value) ? "container" : "process";
    }

    private static String env(String name, String defaultValue) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? defaultValue : value.trim();
    }

    private static int intEnv(String name, int defaultValue) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private static boolean boolEnv(String name, boolean defaultValue) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? defaultValue : Boolean.parseBoolean(value.trim());
    }

    private static Path pathEnv(String name, Path defaultValue) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? defaultValue : Path.of(value.trim());
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
