package com.ojsystem.server.student;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.StudentChecklistView;
import com.ojsystem.server.teacher.AnalysisRow;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** FR-L-02：自查清单只聚合基础错误，并给出最近一次提交。 */
class StudentChecklistServiceTest {

    private static final Instant BASE = Instant.parse("2026-12-04T00:00:00Z");

    @Test
    void aggregatesOnlyChecklistCategories() {
        List<AnalysisRow> rows = List.of(
                row(1, "COMPILE_ERROR", null, null, BASE),
                row(2, "COMPILE_ERROR", null, null, BASE.plusSeconds(1)),
                row(3, "RUNTIME_ERROR", 0, 10, BASE.plusSeconds(2), "NULL_POINTER"),
                row(4, "WRONG_ANSWER", 8, 10, BASE.plusSeconds(3)),
                row(5, "WRONG_ANSWER", 3, 10, BASE.plusSeconds(4)),
                row(6, "TIME_LIMIT_EXCEEDED", 1, 10, BASE.plusSeconds(5)),
                row(7, "ACCEPTED", 10, 10, BASE.plusSeconds(6)));

        StudentChecklistView view = StudentChecklistService.build(rows, BASE);

        assertEquals(3, view.items().size());
        assertEquals("COMPILE_ERROR", view.items().get(0).category());
        assertEquals(2, view.items().get(0).count());
        assertEquals(2, view.items().get(0).lastSubmissionId());
        assertEquals(BASE.plusSeconds(1).toEpochMilli(), view.items().get(0).lastSubmittedAt());
        assertEquals("编译错误", view.items().get(0).label());
        assertEquals("检查语法、括号与变量声明", view.items().get(0).suggestion());

        assertEquals("NULL_POINTER", view.items().get(1).category());
        assertEquals("空指针", view.items().get(1).label());
        assertEquals("PARTIAL_FAIL", view.items().get(2).category());
        assertEquals(1, view.items().get(2).count());
        assertEquals(BASE.toEpochMilli(), view.generatedAt());
    }

    @Test
    void emptyRowsProduceEmptyItems() {
        StudentChecklistView view = StudentChecklistService.build(List.of(), BASE);
        assertTrue(view.items().isEmpty());
        assertEquals(BASE.toEpochMilli(), view.generatedAt());
    }

    private static AnalysisRow row(long submissionId, String status, Integer passed, Integer total,
                                   Instant createdAt) {
        return row(submissionId, status, passed, total, createdAt, null);
    }

    private static AnalysisRow row(long submissionId, String status, Integer passed, Integer total,
                                   Instant createdAt, String reasonCodes) {
        return new AnalysisRow(submissionId, 9L, 100L, "题目", "循环,数组", "计科2401",
                status, createdAt, passed, total, 120L, reasonCodes);
    }
}
