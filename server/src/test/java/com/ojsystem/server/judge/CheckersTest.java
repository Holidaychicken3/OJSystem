package com.ojsystem.server.judge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.model.DataSourceType;
import com.ojsystem.common.model.TestCase;
import com.ojsystem.server.judge.checker.Checker;
import com.ojsystem.server.judge.checker.ExactChecker;
import com.ojsystem.server.judge.checker.FloatToleranceChecker;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class CheckersTest {

    private static final Path WORK = Path.of(".");

    @Test
    void exactCheckerIgnoresOnlyTrailingNewlines() {
        ExactChecker checker = new ExactChecker();
        assertTrue(checker.check(testCase("3"), "3\n", WORK, 1L).passed());
        assertTrue(checker.check(testCase("3"), "3\r\n\r\n", WORK, 1L).passed());
        assertFalse(checker.check(testCase("3"), "3 ", WORK, 1L).passed());
        assertFalse(checker.check(testCase("3"), " 3", WORK, 1L).passed());
        assertFalse(checker.check(testCase("3"), "4", WORK, 1L).passed());
    }

    @Test
    void floatCheckerUsesAbsoluteTolerance() {
        FloatToleranceChecker checker = new FloatToleranceChecker(1e-6);
        assertTrue(checker.check(testCase("1.0"), "1.0000001\n", WORK, 1L).passed());
        assertFalse(checker.check(testCase("1.0"), "1.1", WORK, 1L).passed());
        assertFalse(checker.check(testCase("1.0 2.0"), "1.0", WORK, 1L).passed());
        Checker.CheckOutcome nonNumeric = checker.check(testCase("1.0"), "abc", WORK, 1L);
        assertFalse(nonNumeric.passed());
        assertFalse(nonNumeric.systemError());
    }

    private static TestCase testCase(String expected) {
        return new TestCase(null, 0L, 1, "", expected, DataSourceType.IMPORTED, "in", "out");
    }
}
