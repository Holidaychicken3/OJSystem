package com.ojsystem.server.judge.checker;

import com.ojsystem.common.model.TestCase;
import java.nio.file.Path;

/** 浮点容差校验器：按空白分词，逐项按绝对误差比较（FR-J-05.4 示例）。 */
public final class FloatToleranceChecker implements Checker {

    private final double epsilon;

    public FloatToleranceChecker(double epsilon) {
        this.epsilon = Math.abs(epsilon);
    }

    @Override
    public CheckOutcome check(TestCase testCase, String userOutput, Path workRoot, long taskId) {
        String[] actual = tokens(userOutput);
        String[] expected = tokens(testCase.expectedOutput());
        if (actual.length != expected.length) {
            return CheckOutcome.fail();
        }
        for (int i = 0; i < actual.length; i++) {
            double a;
            double b;
            try {
                a = Double.parseDouble(actual[i]);
                b = Double.parseDouble(expected[i]);
            } catch (NumberFormatException e) {
                return CheckOutcome.fail();
            }
            if (Double.isNaN(a) || Double.isNaN(b)) {
                if (!(Double.isNaN(a) && Double.isNaN(b))) {
                    return CheckOutcome.fail();
                }
                continue;
            }
            if (Math.abs(a - b) > epsilon) {
                return CheckOutcome.fail();
            }
        }
        return CheckOutcome.pass();
    }

    private static String[] tokens(String value) {
        if (value == null || value.isBlank()) {
            return new String[0];
        }
        return value.trim().split("\\s+");
    }
}
