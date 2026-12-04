package com.ojsystem.server.judge.checker;

import com.ojsystem.common.model.TestCase;
import java.nio.file.Path;

/** 精确匹配：仅忽略末尾换行差异，其余逐字符比较（FR-J-05.3）。 */
public final class ExactChecker implements Checker {

    @Override
    public CheckOutcome check(TestCase testCase, String userOutput, Path workRoot, long taskId) {
        String actual = stripTrailingNewlines(userOutput);
        String expected = stripTrailingNewlines(testCase.expectedOutput());
        return actual.equals(expected) ? CheckOutcome.pass() : CheckOutcome.fail();
    }

    static String stripTrailingNewlines(String value) {
        if (value == null) {
            return "";
        }
        int end = value.length();
        while (end > 0) {
            char c = value.charAt(end - 1);
            if (c == '\n' || c == '\r') {
                end--;
            } else {
                break;
            }
        }
        return value.substring(0, end);
    }
}
