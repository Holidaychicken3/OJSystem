package com.ojsystem.server.teacher;

/** 讲题队列聚合行：失败学生数只统计 WA/TLE/MLE（Q-14）。 */
public record TalkQueueAggregate(long problemId, String title, Long currentVersionId,
                                 int submittedStudents, int failedStudents) {
}
