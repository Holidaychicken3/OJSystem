package com.ojsystem.server.ai;

import com.ojsystem.common.api.AnalysisDefectView;
import com.ojsystem.common.api.AnalysisResultView;
import com.ojsystem.common.model.TestCase;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 隐藏用例泄露检查（FR-A-04.5、S7 §6.3 / S7-R7）。
 *
 * <p>规范化长度 ≥16 的隐藏行按整行包含检测；4..15 的隐藏行按整行相等检测；
 * 小于 4 的行无法可靠判别，记录为限制。</p>
 */
public final class LeakGuard {

    private static final int CONTAINS_MIN_LENGTH = 16;
    private static final int LINE_EQUAL_MIN_LENGTH = 4;

    public boolean leaks(AnalysisResultView result, List<TestCase> hiddenCases) {
        if (result == null || hiddenCases == null || hiddenCases.isEmpty()) {
            return false;
        }
        String output = outputText(result);
        if (output.isBlank()) {
            return false;
        }
        Set<String> outputLines = new HashSet<>();
        for (String line : output.split("\n", -1)) {
            String normalized = normalize(line);
            if (!normalized.isEmpty()) {
                outputLines.add(normalized);
            }
        }
        for (TestCase testCase : hiddenCases) {
            if (containsHiddenLine(testCase.inputText(), output, outputLines)
                    || containsHiddenLine(testCase.expectedOutput(), output, outputLines)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsHiddenLine(String hiddenText, String output,
                                              Set<String> outputLines) {
        if (hiddenText == null) {
            return false;
        }
        for (String line : hiddenText.split("\n", -1)) {
            String normalized = normalize(line);
            if (normalized.length() >= CONTAINS_MIN_LENGTH) {
                if (output.contains(normalized)) {
                    return true;
                }
            } else if (normalized.length() >= LINE_EQUAL_MIN_LENGTH) {
                if (outputLines.contains(normalized)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static String outputText(AnalysisResultView result) {
        StringBuilder builder = new StringBuilder();
        append(builder, result.summary());
        if (result.defects() != null) {
            for (AnalysisDefectView defect : result.defects()) {
                append(builder, defect.reason());
                append(builder, defect.suggestion());
                append(builder, defect.snippet());
            }
        }
        append(builder, result.rawText());
        return builder.toString();
    }

    private static void append(StringBuilder builder, String value) {
        if (value != null && !value.isEmpty()) {
            builder.append(value).append('\n');
        }
    }

    private static String normalize(String line) {
        return line == null ? "" : line.trim().replaceAll("\\s+", " ");
    }
}
