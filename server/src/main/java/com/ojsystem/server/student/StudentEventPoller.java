package com.ojsystem.server.student;

import com.ojsystem.common.protocol.ServerEvent;
import com.ojsystem.server.dao.SubmissionDao;
import com.ojsystem.server.dao.SubmissionDao.StatusEventRow;
import com.ojsystem.server.sse.EventHub;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 判题状态事件投递器。
 *
 * <p>判题在独立进程写入 {@code submission_status_event}，本类在 API 进程按游标读取并投递
 * {@link ServerEvent#SUBMISSION_STATUS}，保证跨进程与状态顺序（FR-S-06.1）。</p>
 */
public final class StudentEventPoller implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(StudentEventPoller.class);
    private static final int BATCH_SIZE = 200;

    private final SubmissionDao submissionDao;
    private final EventHub eventHub;
    private final AtomicLong cursor;
    private ScheduledExecutorService scheduler;

    public StudentEventPoller(SubmissionDao submissionDao, EventHub eventHub) {
        this.submissionDao = submissionDao;
        this.eventHub = eventHub;
        this.cursor = new AtomicLong();
    }

    public synchronized void start() {
        if (scheduler != null) {
            return;
        }
        cursor.set(submissionDao.maxStatusEventId());
        scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "oj-student-events");
            thread.setDaemon(true);
            return thread;
        });
        scheduler.scheduleWithFixedDelay(this::pollOnce, 0, 300, TimeUnit.MILLISECONDS);
    }

    /** 读取并投递一批事件；测试可直接调用。 */
    public void pollOnce() {
        try {
            List<StatusEventRow> rows =
                    submissionDao.readStatusEventsAfter(cursor.get(), BATCH_SIZE);
            for (StatusEventRow row : rows) {
                eventHub.publish(row.studentId(), ServerEvent.SUBMISSION_STATUS, Map.of(
                        "submissionId", row.submissionId(),
                        "problemId", row.problemId(),
                        "status", row.status(),
                        "updatedAt", row.createdAtMillis()));
                cursor.set(row.id());
            }
        } catch (RuntimeException e) {
            log.warn("读取判题状态事件失败，下一轮重试 | cursor={}", cursor.get(), e);
        }
    }

    public long cursor() {
        return cursor.get();
    }

    @Override
    public synchronized void close() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
    }
}
