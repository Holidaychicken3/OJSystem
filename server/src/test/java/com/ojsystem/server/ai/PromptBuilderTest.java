package com.ojsystem.server.ai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.model.CaseResult;
import com.ojsystem.common.model.CaseResultStatus;
import com.ojsystem.common.model.DataSourceType;
import com.ojsystem.common.model.JudgeRecord;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemStatus;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.Submission;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/** S7 §5.2：提示词只包含公开信息，且代码超限时首尾保留。 */
class PromptBuilderTest {

    private final PromptBuilder builder = new PromptBuilder();

    @Test
    void promptContainsPublicJudgeSummaryButNoIdentityOrHiddenCases() {
        AnalysisRequest request = builder.studentRequest(problem(), version(), submission(code()),
                record(), List.of(new CaseResult(1L, 1L, 1, CaseResultStatus.FAILED, 12, 20, 30,
                        "WRONG_ANSWER")), 60_000);

        String prompt = request.userPrompt();
        assertTrue(prompt.contains("A+B"));
        assertTrue(prompt.contains("WRONG_ANSWER"));
        assertTrue(prompt.contains("timeMs=12"));
        assertTrue(prompt.contains("1\tpublic class Main {"));
        assertFalse(prompt.contains("20230001"));
        assertFalse(prompt.contains("张三"));
        assertFalse(prompt.contains("hidden-input"));
        assertFalse(prompt.contains("hidden-output"));
    }

    @Test
    void longCodeKeepsHeadAndTailWithTruncationMarker() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < 400; i++) {
            code.append("// line ").append(i).append('\n');
        }
        AnalysisRequest request = builder.studentRequest(problem(), version(),
                submission(code.toString()), record(), List.of(), 400);

        String prompt = request.userPrompt();
        assertTrue(prompt.contains("已截断"));
        assertTrue(prompt.contains("line 0"));
        assertTrue(prompt.contains("line 399"));
    }

    private static Problem problem() {
        return new Problem(1L, "A+B", "# 题面\n求和", "两个整数", "一个整数", "1 2 -> 3", "数组",
                "EASY", ProblemStatus.PUBLISHED, 3L, 9L, Instant.now(), Instant.now());
    }

    private static ProblemVersion version() {
        return new ProblemVersion(3L, 1L, 1, DataSourceType.IMPORTED, null, null, "checker",
                1000, 256, 2, null, null, 9L, Instant.now(), null, null);
    }

    private static Submission submission(String code) {
        return new Submission(7L, 100L, 1L, 3L, code, "hash", "java",
                JudgeStatus.WRONG_ANSWER, Instant.now(), Instant.now());
    }

    private static JudgeRecord record() {
        return new JudgeRecord(11L, 7L, 3L, JudgeStatus.WRONG_ANSWER, 10, 3, 120, 30, 40,
                null, Instant.now(), Instant.now());
    }

    private static String code() {
        return "public class Main {\n    public static void main(String[] args) {\n    }\n}\n";
    }
}
