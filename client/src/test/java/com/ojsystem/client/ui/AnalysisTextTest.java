package com.ojsystem.client.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.ojsystem.common.api.AnalysisDefectView;
import com.ojsystem.common.api.AnalysisResultView;
import com.ojsystem.common.api.AnalysisTaskView;
import com.ojsystem.common.json.Json;
import java.util.List;
import org.junit.jupiter.api.Test;

/** S7 客户端：AI 文案映射与 DTO 解析。 */
class AnalysisTextTest {

    @Test
    void mapsDefectTypesAndStatuses() {
        assertEquals("空指针", AnalysisText.type("NULL_POINTER"));
        assertEquals("未知", AnalysisText.type("WHATEVER"));
        assertEquals("分析中", AnalysisText.status("RUNNING"));
        assertEquals("部分完成", AnalysisText.batchStatus("PARTIAL"));
        assertEquals("分析超时，可稍后重试", AnalysisText.failure("AI_TIMEOUT"));
    }

    @Test
    void parsesAnalysisTaskViewWithResult() {
        AnalysisResultView result = new AnalysisResultView("OK", "空指针风险",
                List.of(new AnalysisDefectView("NULL_POINTER", 2, 3, "未判空", "先判空", "x")),
                List.of(), false, null, null, null, 1_700_000_000_000L);
        AnalysisTaskView view = new AnalysisTaskView(12L, 7L, "SUCCEEDED", true,
                1_700_000_000_000L, 42L, "stub-model", null, result);

        AnalysisTaskView parsed = Json.read(Json.write(view), AnalysisTaskView.class);

        assertEquals("SUCCEEDED", parsed.status());
        assertEquals(1, parsed.result().defects().size());
        assertEquals("NULL_POINTER", parsed.result().defects().get(0).type());
        assertEquals(2, parsed.result().defects().get(0).startLine());
    }
}
