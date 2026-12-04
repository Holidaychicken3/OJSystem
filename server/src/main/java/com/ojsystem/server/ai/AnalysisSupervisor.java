package com.ojsystem.server.ai;

import com.ojsystem.common.model.AiAnalysis;
import com.ojsystem.server.dao.AnalysisDao;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * AI 分析任务调度器：独立线程池轮询 PENDING 任务，与判题线程池完全隔离（FR-A-02）。
 *
 * <p>默认每 500 ms 领取一次，并发数由 {@code OJS_AI_CONCURRENCY} 控制（默认 2）。</p>
 */
public final class AnalysisSupervisor implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(AnalysisSupervisor.class);
    private static final long POLL_INTERVAL_MS = 500;

    private final AnalysisDao analysisDao;
    private final AnalysisService analysisService;
    private final int concurrency;
    private final AtomicInteger running = new AtomicInteger();
    private ScheduledExecutorService scheduler;
    private ExecutorService workers;

    public AnalysisSupervisor(AnalysisDao analysisDao, AnalysisService analysisService,
                              AiConfig config) {
        this.analysisDao = analysisDao;
        this.analysisService = analysisService;
        this.concurrency = Math.max(1, config.concurrency());
    }

    public synchronized void start() {
        if (scheduler != null) {
            return;
        }
        analysisDao.resetRunningToPending();
        workers = Executors.newFixedThreadPool(concurrency, runnable -> {
            Thread thread = new Thread(runnable, "oj-ai-worker");
            thread.setDaemon(true);
            return thread;
        });
        scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "oj-ai-supervisor");
            thread.setDaemon(true);
            return thread;
        });
        scheduler.scheduleWithFixedDelay(this::pollOnce, 0, POLL_INTERVAL_MS,
                TimeUnit.MILLISECONDS);
        log.info("AI analysis supervisor started | concurrency={}", concurrency);
    }

    /** 领取并提交可执行任务；测试可直接调用。 */
    public void pollOnce() {
        int slots = concurrency - running.get();
        if (slots <= 0) {
            return;
        }
        List<AiAnalysis> tasks;
        try {
            tasks = analysisDao.claimNextPending(slots);
        } catch (RuntimeException e) {
            log.warn("领取 AI 分析任务失败，下一轮重试", e);
            return;
        }
        for (AiAnalysis task : tasks) {
            running.incrementAndGet();
            try {
                workers.submit(() -> runTask(task));
            } catch (RejectedExecutionException e) {
                running.decrementAndGet();
                log.warn("AI 分析任务被拒绝 | analysisId={}", task.id());
            }
        }
    }

    private void runTask(AiAnalysis task) {
        try {
            analysisService.process(task);
        } catch (RuntimeException e) {
            log.warn("AI 分析任务异常 | analysisId={}", task.id(), e);
            try {
                analysisDao.markFailed(task.id(),
                        "{\"parseStatus\":\"FAILED\",\"errorCode\":\"AI_UNAVAILABLE\"}", 0);
            } catch (RuntimeException ignored) {
                // 落库失败只记录，worker 继续处理其它任务
            }
        } finally {
            running.decrementAndGet();
        }
    }

    public int runningCount() {
        return running.get();
    }

    @Override
    public synchronized void close() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        if (workers != null) {
            workers.shutdownNow();
            workers = null;
        }
        log.info("AI analysis supervisor stopped");
    }
}
