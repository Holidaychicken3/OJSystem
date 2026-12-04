package com.ojsystem.common.api;

/** 讲题队列条目。failureRate 为失败学生数 / 提交过该题的学生数。 */
public record TalkQueueItem(
        long problemId,
        String title,
        Long currentVersionId,
        int submittedStudents,
        int failedStudents,
        double failureRate,
        boolean suggested) {
}
