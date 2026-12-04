package com.ojsystem.server.judge.sandbox;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.TimeUnit;

/**
 * 限量收集子进程输出：超过上限后停止保存但继续排空管道，避免子进程因管道写满而阻塞。
 */
final class OutputCollector implements Runnable {

    private final InputStream input;
    private final int limitBytes;
    private final Charset charset;
    private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
    private final MessageDigest digest;
    private volatile boolean exceeded;
    private volatile String hash = "";
    private Thread thread;
    private boolean finished;

    OutputCollector(InputStream input, int limitBytes) {
        this(input, limitBytes, StandardCharsets.UTF_8);
    }

    OutputCollector(InputStream input, int limitBytes, Charset charset) {
        this.input = input;
        this.limitBytes = Math.max(1024, limitBytes);
        this.charset = charset;
        try {
            this.digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    void start() {
        thread = new Thread(this, "oj-sandbox-output");
        thread.setDaemon(true);
        thread.start();
    }

    @Override
    public void run() {
        byte[] chunk = new byte[8192];
        try {
            int read;
            while ((read = input.read(chunk)) != -1) {
                digest.update(chunk, 0, read);
                synchronized (buffer) {
                    int remaining = limitBytes - buffer.size();
                    if (remaining > 0) {
                        buffer.write(chunk, 0, Math.min(remaining, read));
                    }
                    if (read > remaining) {
                        exceeded = true;
                    }
                }
            }
        } catch (IOException ignored) {
            // 进程被杀时管道关闭属正常结束
        } finally {
            synchronized (this) {
                hash = "sha256:" + HexFormat.of().formatHex(digest.digest());
                finished = true;
                notifyAll();
            }
        }
    }

    void await(long timeoutMs) {
        Thread current = thread;
        if (current == null) {
            return;
        }
        try {
            current.join(timeoutMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        if (current.isAlive()) {
            waitForFlag(timeoutMs);
        }
    }

    private synchronized void waitForFlag(long timeoutMs) {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (!finished && System.nanoTime() < deadline) {
            try {
                wait(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    boolean exceeded() {
        return exceeded;
    }

    String hash() {
        return hash;
    }

    byte[] bytes() {
        synchronized (buffer) {
            return buffer.toByteArray();
        }
    }

    String text() {
        return new String(bytes(), charset);
    }

    String tail(int maxBytes) {
        byte[] all = bytes();
        int from = Math.max(0, all.length - maxBytes);
        return new String(all, from, all.length - from, charset);
    }
}
