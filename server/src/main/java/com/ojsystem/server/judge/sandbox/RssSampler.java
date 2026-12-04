package com.ojsystem.server.judge.sandbox;

import java.io.IOException;
import java.nio.charset.Charset;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 采样进程 RSS 与后代数量。
 *
 * <p>Windows 下通过 {@code tasklist /FO CSV /NH} 读取 Working Set；每 200 ms 一次。
 * 后代计数使用独立线程（每 100 ms），避免串行的 {@code tasklist} 调用推迟进程数超限的发现。
 * 采样粒度与后代动态变化会带来误差，已写入 S4 局限报告。</p>
 */
final class RssSampler implements AutoCloseable {

    private final Process process;
    private final int memoryLimitMb;
    private final int maxProcesses;
    private final Duration interval;
    private volatile long peakKb;
    private volatile boolean memoryExceeded;
    private volatile boolean processExceeded;
    private volatile boolean metricUnavailable;
    private volatile boolean running = true;
    private volatile int maxDescendants;
    private Thread pidThread;
    private Thread rssThread;

    RssSampler(Process process, int memoryLimitMb, int maxProcesses, Duration interval) {
        this.process = process;
        this.memoryLimitMb = memoryLimitMb;
        this.maxProcesses = maxProcesses;
        this.interval = interval;
    }

    void start() {
        // 后代计数独立成线程：tasklist 单次约 1–2 秒，若与 RSS 采样串行会推迟进程数超限的发现
        pidThread = new Thread(this::pidLoop, "oj-sandbox-pids");
        pidThread.setDaemon(true);
        pidThread.start();
        rssThread = new Thread(this::rssLoop, "oj-sandbox-rss");
        rssThread.setDaemon(true);
        rssThread.start();
    }

    private void pidLoop() {
        while (running && process.isAlive()) {
            sampleDescendants();
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        sampleDescendants();
    }

    private void rssLoop() {
        while (running && process.isAlive()) {
            sampleMemory();
            try {
                Thread.sleep(Math.max(50, interval.toMillis()));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        sampleMemory();
    }

    private Set<Long> snapshots() {
        Set<Long> pids = new LinkedHashSet<>();
        pids.add(process.pid());
        try {
            process.descendants().forEach(handle -> pids.add(handle.pid()));
        } catch (RuntimeException ignored) {
            // 进程已退出
        }
        return pids;
    }

    private void sampleDescendants() {
        Set<Long> pids = snapshots();
        if (pids.size() - 1 > maxProcesses) {
            processExceeded = true;
        }
        maxDescendants = Math.max(maxDescendants, pids.size() - 1);
    }

    private void sampleMemory() {
        Set<Long> pids = snapshots();
        Long totalKb = readTasklist(pids);
        if (totalKb == null) {
            metricUnavailable = true;
            return;
        }
        peakKb = Math.max(peakKb, totalKb);
        if (totalKb / 1024 > memoryLimitMb) {
            memoryExceeded = true;
        }
    }

    private Long readTasklist(Set<Long> pids) {
        try {
            Process tasklist = new ProcessBuilder("tasklist", "/FO", "CSV", "/NH")
                    .redirectErrorStream(true).start();
            List<String> lines;
            try (var reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(tasklist.getInputStream(), Charset.defaultCharset()))) {
                lines = reader.lines().toList();
            }
            boolean finished = tasklist.waitFor(3, java.util.concurrent.TimeUnit.SECONDS);
            if (!finished) {
                tasklist.destroyForcibly();
                return null;
            }
            long totalKb = 0;
            boolean matched = false;
            for (String line : lines) {
                String[] parts = line.split("\",\"", -1);
                if (parts.length < 5) {
                    continue;
                }
                String pidText = parts[1].replace("\"", "").trim();
                long pid;
                try {
                    pid = Long.parseLong(pidText);
                } catch (NumberFormatException e) {
                    continue;
                }
                if (!pids.contains(pid)) {
                    continue;
                }
                String memory = parts[4].replace("\"", "").replace(",", "").replace("K", "").trim();
                try {
                    totalKb += Long.parseLong(memory);
                    matched = true;
                } catch (NumberFormatException ignored) {
                    // 忽略无法解析的行
                }
            }
            return matched ? totalKb : 0L;
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        }
    }

    boolean memoryExceeded() {
        return memoryExceeded;
    }

    boolean processExceeded() {
        return processExceeded;
    }

    int maxDescendants() {
        return maxDescendants;
    }

    boolean metricUnavailable() {
        return metricUnavailable;
    }

    Integer peakMb() {
        return metricUnavailable && peakKb == 0 ? null : (int) (peakKb / 1024);
    }

    @Override
    public void close() {
        running = false;
        join(pidThread);
        join(rssThread);
    }

    private static void join(Thread thread) {
        if (thread == null) {
            return;
        }
        thread.interrupt();
        try {
            thread.join(1000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
