package com.ojsystem.server.ai;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.AnalysisDefectView;
import com.ojsystem.common.api.AnalysisResultView;
import com.ojsystem.common.model.DataSourceType;
import com.ojsystem.common.model.TestCase;
import java.util.List;
import org.junit.jupiter.api.Test;

/** S7 §6.3 / S7-R7：隐藏用例泄露检测。 */
class LeakGuardTest {

    private final LeakGuard guard = new LeakGuard();

    @Test
    void longHiddenLineIsRejected() {
        TestCase hidden = testCase("hidden-input-line-123456",
                "hidden-expected-output-123456");
        AnalysisResultView result = result("模型复述：hidden-expected-output-123456");

        assertTrue(guard.leaks(result, List.of(hidden)));
    }

    @Test
    void shortHiddenLineRequiresExactLineMatch() {
        AnalysisResultView inline = result("结果是 3 55 之类的内容");
        assertFalse(guard.leaks(inline, List.of(testCase("3 55", "3 55"))));

        AnalysisResultView standalone = result("说明\n3 55\n结束");
        assertTrue(guard.leaks(standalone, List.of(testCase("3 55", "3 55"))));
    }

    @Test
    void tooShortLineIsIgnored() {
        assertFalse(guard.leaks(result("YES"), List.of(testCase("YES", "OK"))));
    }

    @Test
    void noHiddenCasesOrNoOutputPasses() {
        assertFalse(guard.leaks(result("任何内容"), List.of()));
        assertFalse(guard.leaks(result(null), List.of(testCase("hidden-input-line-123456", "x"))));
    }

    private static AnalysisResultView result(String text) {
        if (text == null) {
            return new AnalysisResultView("OK", null, List.of(), List.of(), false, null,
                    null, null, 0);
        }
        return new AnalysisResultView("OK", text,
                List.of(new AnalysisDefectView("LOGIC", 1, 1, text, text, null)),
                List.of(), false, null, null, null, 0);
    }

    private static TestCase testCase(String input, String expected) {
        return new TestCase(1L, 1L, 1, input, expected, DataSourceType.IMPORTED, null, null);
    }
}
