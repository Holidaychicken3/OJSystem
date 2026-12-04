package com.ojsystem.server.teacher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.ojsystem.common.api.TeachingAnalysisView;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** FR-L-04：按题目/知识点/班级的聚合口径与排序。 */
class TeachingAnalysisServiceTest {

    private static final Instant BASE = Instant.parse("2026-12-04T00:00:00Z");
    private static final long S1 = 11L;
    private static final long S2 = 12L;
    private static final long S3 = 13L;

    private static final List<AnalysisRow> ROWS = List.of(
            row(1, S1, 100, "A+B", "循环,数组", "1班", "WRONG_ANSWER", 5, 10, 100L),
            row(2, S1, 100, "A+B", "循环,数组", "1班", "ACCEPTED", 10, 10, 200L),
            row(3, S2, 100, "A+B", "循环,数组", "2班", "WRONG_ANSWER", 8, 10, 300L),
            row(4, S3, 100, "A+B", "循环,数组", null, "COMPILE_ERROR", null, null, null),
            row(5, S1, 200, "数组求和", "数组", "1班", "TIME_LIMIT_EXCEEDED", 1, 10, 50L));

    @Test
    void aggregatesByProblem() {
        TeachingAnalysisView view = TeachingAnalysisService.build(ROWS,
                TeachingAnalysisService.Dimension.PROBLEM, BASE);

        assertEquals("PROBLEM", view.dimension());
        assertEquals(ErrorClassifier.RULE_VERSION, view.ruleVersion());
        assertEquals(2, view.items().size());

        TeachingAnalysisView.Item first = view.items().get(0);
        assertEquals("200", first.key());
        assertEquals("数组求和", first.label());
        assertEquals(1, first.problemCount());
        assertEquals(1, first.submissionCount());
        assertEquals(1, first.submittedStudents());
        assertEquals(0, first.passedStudents());
        assertEquals(0.0, first.passRate());
        assertEquals(1, first.failedStudents());
        assertEquals(1.0, first.failureRate());
        assertEquals(50.0, first.averageElapsedMs());
        assertEquals(List.of(5L), first.submissionIds());

        TeachingAnalysisView.Item second = view.items().get(1);
        assertEquals("100", second.key());
        assertEquals(4, second.submissionCount());
        assertEquals(3, second.submittedStudents());
        assertEquals(1, second.passedStudents());
        assertEquals(1.0 / 3.0, second.passRate(), 1e-9);
        assertEquals(2, second.failedStudents());
        assertEquals(2.0 / 3.0, second.failureRate(), 1e-9);
        assertEquals(200.0, second.averageElapsedMs());
        assertEquals(List.of(1L, 2L, 3L, 4L), second.submissionIds());
        assertEquals(1, second.errorDistribution().get("MASS_FAIL"));
        assertEquals(1, second.errorDistribution().get("PARTIAL_FAIL"));
        assertEquals(1, second.errorDistribution().get("COMPILE_ERROR"));
        assertNull(second.errorDistribution().get("TIMEOUT"));
    }

    @Test
    void aggregatesByKnowledgePoint() {
        TeachingAnalysisView view = TeachingAnalysisService.build(ROWS,
                TeachingAnalysisService.Dimension.KNOWLEDGE, BASE);

        assertEquals(2, view.items().size());
        TeachingAnalysisView.Item arrays = item(view, "数组");
        assertEquals(2, arrays.problemCount());
        assertEquals(5, arrays.submissionCount());
        assertEquals(2, arrays.failedStudents());
        assertEquals(2.0 / 3.0, arrays.failureRate(), 1e-9);
        assertEquals(List.of(1L, 2L, 3L, 4L, 5L), arrays.submissionIds());

        TeachingAnalysisView.Item loops = item(view, "循环");
        assertEquals(1, loops.problemCount());
        assertEquals(4, loops.submissionCount());
    }

    @Test
    void aggregatesByClass() {
        TeachingAnalysisView view = TeachingAnalysisService.build(ROWS,
                TeachingAnalysisService.Dimension.CLASS, BASE);

        assertEquals(3, view.items().size());
        TeachingAnalysisView.Item classOne = view.items().get(0);
        assertEquals("1班", classOne.key());
        assertEquals(3, classOne.submissionCount());
        assertEquals(1, classOne.submittedStudents());
        assertEquals(1, classOne.passedStudents());
        assertEquals(1.0, classOne.passRate());
        assertEquals(1, classOne.failedStudents());
        assertEquals(1.0, classOne.failureRate());
        assertEquals(117.0, classOne.averageElapsedMs());

        assertEquals("2班", view.items().get(1).key());
        assertEquals("未分班", view.items().get(2).key());
        assertEquals(0.0, view.items().get(2).failureRate());
        assertEquals(0.0, view.items().get(2).averageElapsedMs());
    }

    @Test
    void emptyRowsProduceEmptyItems() {
        TeachingAnalysisView view = TeachingAnalysisService.build(List.of(),
                TeachingAnalysisService.Dimension.PROBLEM, BASE);
        assertEquals(0, view.items().size());
        assertEquals(BASE.toEpochMilli(), view.generatedAt());
    }

    private static TeachingAnalysisView.Item item(TeachingAnalysisView view, String key) {
        return view.items().stream()
                .filter(item -> item.key().equals(key))
                .findFirst()
                .orElseThrow();
    }

    private static AnalysisRow row(long submissionId, long studentId, long problemId, String title,
                                   String knowledge, String className, String status,
                                   Integer passed, Integer total, Long elapsedMs) {
        return new AnalysisRow(submissionId, studentId, problemId, title, knowledge, className,
                status, BASE.plusSeconds(submissionId), passed, total, elapsedMs, null);
    }
}
