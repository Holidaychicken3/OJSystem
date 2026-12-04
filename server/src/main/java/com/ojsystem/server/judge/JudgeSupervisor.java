package com.ojsystem.server.judge;

import java.io.File;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * API 进程内的判题进程守护：拉起 {@link JudgeWorker}，异常退出 5 秒后重启。
 *
 * <p>关闭时先杀 worker 的后代（学生进程）再杀 worker；未完成任务由 worker 重启后的
 * 恢复逻辑放回队列。</p>
 */
public final class JudgeSupervisor {

    private static final Logger log = LoggerFactory.getLogger(JudgeSupervisor.class);

    private final JudgeConfig config;
    private volatile Process worker;
    private volatile boolean stopping;
    private Thread thread;

    private JudgeSupervisor(JudgeConfig config) {
        this.config = config;
    }

    public static JudgeSupervisor startIfEnabled(JudgeConfig config) {
        if (!config.workerEnabled()) {
            log.info("Judge supervisor disabled by OJS_JUDGE_WORKER_ENABLED=false");
            return null;
        }
        JudgeSupervisor supervisor = new JudgeSupervisor(config);
        supervisor.start();
        return supervisor;
    }

    private void start() {
        thread = new Thread(this::loop, "oj-judge-supervisor");
        thread.setDaemon(true);
        thread.start();
    }

    private void loop() {
        while (!stopping) {
            try {
                Process process = new ProcessBuilder(command()).inheritIO().start();
                worker = process;
                log.info("Judge worker launched | pid={}", process.pid());
                int exit = process.waitFor();
                worker = null;
                if (stopping) {
                    break;
                }
                log.warn("Judge worker exited unexpectedly | code={} | restart in 5s", exit);
                Thread.sleep(5000);
            } catch (IOException e) {
                log.error("Failed to launch judge worker, retry in 5s", e);
                sleepQuietly(5000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    public void stop() {
        stopping = true;
        Process process = worker;
        if (process != null) {
            try {
                process.descendants().forEach(ProcessHandle::destroyForcibly);
            } catch (RuntimeException ignored) {
                // 已退出
            }
            process.destroyForcibly();
            try {
                process.waitFor(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        Thread current = thread;
        if (current != null) {
            current.interrupt();
        }
        log.info("Judge supervisor stopped");
    }

    private List<String> command() {
        Path javaHome = Path.of(System.getProperty("java.home"));
        Path java = javaHome.resolve("bin").resolve("java.exe");
        String executable = Files.isRegularFile(java) ? java.toString() : "java";
        String classpath = buildClasspath();
        return List.of(executable, "-Dfile.encoding=UTF-8", "-cp", classpath,
                "com.ojsystem.server.judge.JudgeWorker");
    }

    /**
     * 组装子进程类路径。
     *
     * <p>{@code mvn exec:java} 运行时 {@code java.class.path} 只包含 Maven 自身启动器，
     * 项目类与依赖实际由 exec 插件的类加载器持有，因此需要额外收集 URLClassLoader 的
     * 资源位置与 JudgeWorker 的 code source。</p>
     */
    private static String buildClasspath() {
        Set<String> entries = new LinkedHashSet<>();
        addClasspathEntries(System.getProperty("java.class.path", ""), entries);
        collectLoader(JudgeWorker.class.getClassLoader(), entries);
        collectLoader(Thread.currentThread().getContextClassLoader(), entries);
        try {
            var source = JudgeWorker.class.getProtectionDomain().getCodeSource();
            if (source != null && source.getLocation() != null) {
                addUrl(source.getLocation(), entries);
            }
        } catch (RuntimeException ignored) {
            // 忽略安全限制
        }
        log.info("Judge worker classpath entries={}", entries.size());
        return String.join(File.pathSeparator, entries);
    }

    private static void addClasspathEntries(String classpath, Set<String> entries) {
        for (String entry : classpath.split(Pattern.quote(File.pathSeparator))) {
            if (!entry.isBlank()) {
                entries.add(entry);
            }
        }
    }

    private static void collectLoader(ClassLoader loader, Set<String> entries) {
        Set<ClassLoader> visited = new LinkedHashSet<>();
        ClassLoader current = loader;
        while (current != null && visited.add(current)) {
            if (current instanceof URLClassLoader urlClassLoader) {
                for (URL url : urlClassLoader.getURLs()) {
                    addUrl(url, entries);
                }
            }
            current = current.getParent();
        }
    }

    private static void addUrl(URL url, Set<String> entries) {
        if (url == null || !"file".equalsIgnoreCase(url.getProtocol())) {
            return;
        }
        try {
            entries.add(Paths.get(url.toURI()).toString());
        } catch (Exception ignored) {
            // 非本地路径忽略
        }
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
