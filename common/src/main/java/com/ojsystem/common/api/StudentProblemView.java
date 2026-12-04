package com.ojsystem.common.api;

/**
 * 学生题目列表项。
 *
 * @param passRate 通过率（0..1）；无人提交时为 null，客户端展示为“—”
 * @param myStatus {@code NOT_STARTED} / {@code ATTEMPTED} / {@code SOLVED}
 */
public record StudentProblemView(
        long id,
        String title,
        String difficulty,
        String knowledgePoints,
        Double passRate,
        int submittedStudents,
        int passedStudents,
        String myStatus) {
}
