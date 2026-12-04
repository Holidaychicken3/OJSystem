package com.ojsystem.server.teacher;

import com.ojsystem.common.api.TalkQueueItem;
import com.ojsystem.common.api.TalkQueueResponse;
import com.ojsystem.server.dao.SubmissionDao;
import java.util.Comparator;
import java.util.List;

/** 讲题队列统计（FR-T-14，不含 14.5 AI 总结）。 */
public final class TalkQueueService {

    public static final double THRESHOLD = 0.30;

    private final SubmissionDao submissionDao;

    public TalkQueueService(SubmissionDao submissionDao) {
        this.submissionDao = submissionDao;
    }

    public TalkQueueResponse queue(long teacherId) {
        List<TalkQueueItem> items = submissionDao.aggregateTalkQueue(teacherId).stream()
                .map(row -> {
                    double rate = row.submittedStudents() == 0 ? 0.0
                            : (double) row.failedStudents() / row.submittedStudents();
                    return new TalkQueueItem(row.problemId(), row.title(),
                            row.currentVersionId(), row.submittedStudents(),
                            row.failedStudents(), rate, rate >= THRESHOLD);
                })
                .sorted(Comparator.comparingDouble(TalkQueueItem::failureRate).reversed()
                        .thenComparing(Comparator.comparingInt(TalkQueueItem::failedStudents)
                                .reversed())
                        .thenComparingLong(TalkQueueItem::problemId))
                .toList();
        return new TalkQueueResponse(THRESHOLD, items);
    }
}
