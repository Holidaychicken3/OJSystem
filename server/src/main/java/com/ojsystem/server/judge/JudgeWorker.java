package com.ojsystem.server.judge;

import com.ojsystem.common.model.Submission;
import com.ojsystem.server.dao.ProblemDao;
import com.ojsystem.server.dao.SubmissionDao;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.DatabaseConfig;
import com.ojsystem.server.db.DriverManagerConnectionProvider;
import com.ojsystem.server.judge.sandbox.Sandbox;
import com.ojsystem.server.judge.sandbox.SandboxFactory;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 独立判题进程入口。与 API 进程分离，崩溃不影响业务进程（Q-07）。
 *
 * <p>启动时把未完成状态放回队列；主线程按 FIFO 原子领取，固定并发数执行。</p>
 */
public final class JudgeWorker {

    private static final Logger log = LoggerFactory.getLogger(JudgeWorker.class);

    public static void main(String[] args) {
        JudgeConfig config = JudgeConfig.fromEnvironment();
        ConnectionProvider provider = new DriverManagerConnectionProvider(
                DatabaseConfig.fromEnvironment());
        SubmissionDao submissionDao = new SubmissionDao(provider);
        ProblemDao problemDao = new ProblemDao(provider);
        Sandbox sandbox = SandboxFactory.create(config);
        JudgeEngine engine = new JudgeEngine(submissionDao, problemDao, sandbox, config);

        int reset = submissionDao.resetInFlightToQueued(Instant.now());
        if (reset > 0) {
            log.info("Recovered unfinished submissions | count={}", reset);
        }

        Semaphore permits = new Semaphore(config.concurrency());
        AtomicBoolean running = new AtomicBoolean(true);
        AtomicInteger threadIndex = new AtomicInteger();
        ExecutorService pool = Executors.newFixedThreadPool(config.concurrency(), runnable -> {
            Thread thread = new Thread(runnable,
                    "oj-judge-" + threadIndex.incrementAndGet());
            thread.setDaemon(false);
            return thread;
        });

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            running.set(false);
            pool.shutdown();
            try {
                if (!pool.awaitTermination(10, TimeUnit.SECONDS)) {
                    pool.shutdownNow();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                pool.shutdownNow();
            }
            log.info("Judge worker stopped");
        }, "judge-worker-shutdown"));

        log.info("Judge worker started | pid={} | concurrency={} | backend={} | sandboxJre={}",
                ProcessHandle.current().pid(), config.concurrency(), config.backend(),
                config.sandboxJre());

        while (running.get()) {
            try {
                if (!permits.tryAcquire(200, TimeUnit.MILLISECONDS)) {
                    continue;
                }
                Optional<Submission> next = submissionDao.claimNextQueued(Instant.now());
                if (next.isEmpty()) {
                    permits.release();
                    Thread.sleep(config.pollInterval().toMillis());
                    continue;
                }
                Submission submission = next.get();
                pool.submit(() -> {
                    try {
                        engine.judge(submission);
                    } catch (Throwable t) {
                        log.error("Judge task failed unexpectedly | submissionId={}",
                                submission.id(), t);
                    } finally {
                        permits.release();
                    }
                });
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (RuntimeException e) {
                log.error("Judge worker loop error", e);
                try {
                    Thread.sleep(1000);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        pool.shutdown();
    }

    private JudgeWorker() {
    }
}
