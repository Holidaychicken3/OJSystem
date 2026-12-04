package com.ojsystem.server.teacher;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.ojsystem.common.model.JudgeStatus;
import java.util.List;
import org.junit.jupiter.api.Test;

/** FR-L-01：规则错误分类的取值、通过率阈值与幂等性。 */
class ErrorClassifierTest {

    @Test
    void compileErrorIsClassified() {
        assertEquals(ErrorClassifier.COMPILE_ERROR, ErrorClassifier.classify(
                JudgeStatus.COMPILE_ERROR, 0, 10, List.of()));
    }

    @Test
    void timeoutAndMemoryAreClassified() {
        assertEquals(ErrorClassifier.TIMEOUT, ErrorClassifier.classify(
                JudgeStatus.TIME_LIMIT_EXCEEDED, 2, 10, List.of("TIME_LIMIT_EXCEEDED")));
        assertEquals(ErrorClassifier.MEMORY, ErrorClassifier.classify(
                JudgeStatus.MEMORY_LIMIT_EXCEEDED, 2, 10, List.of("MEMORY_LIMIT_EXCEEDED")));
    }

    @Test
    void runtimeExceptionsUseReasonCodes() {
        assertEquals(ErrorClassifier.NULL_POINTER, runtime(List.of("NULL_POINTER", "NONE")));
        assertEquals(ErrorClassifier.INDEX_OUT_OF_BOUNDS,
                runtime(List.of("INDEX_OUT_OF_BOUNDS")));
        assertEquals(ErrorClassifier.ARITHMETIC, runtime(List.of("ARITHMETIC")));
    }

    @Test
    void runtimeWithoutRecognisedReasonIsOther() {
        assertEquals(ErrorClassifier.RUNTIME_OTHER, runtime(List.of("NON_ZERO_EXIT")));
        assertEquals(ErrorClassifier.RUNTIME_OTHER, runtime(List.of()));
        assertEquals(ErrorClassifier.RUNTIME_OTHER, runtime(null));
    }

    @Test
    void runtimeReasonPriorityIsStable() {
        assertEquals(ErrorClassifier.NULL_POINTER, runtime(List.of("ARITHMETIC",
                "INDEX_OUT_OF_BOUNDS", "NULL_POINTER")));
        assertEquals(ErrorClassifier.INDEX_OUT_OF_BOUNDS,
                runtime(List.of("NON_ZERO_EXIT", "INDEX_OUT_OF_BOUNDS", "ARITHMETIC")));
    }

    @Test
    void wrongAnswerUsesPassRateThreshold() {
        assertEquals(ErrorClassifier.PARTIAL_FAIL, wrongAnswer(8, 10));
        assertEquals(ErrorClassifier.PARTIAL_FAIL, wrongAnswer(6, 10));
        assertEquals(ErrorClassifier.MASS_FAIL, wrongAnswer(5, 10));
        assertEquals(ErrorClassifier.MASS_FAIL, wrongAnswer(3, 10));
    }

    @Test
    void systemErrorOrMissingRecordIsUnknown() {
        assertEquals(ErrorClassifier.UNKNOWN, ErrorClassifier.classify(
                JudgeStatus.SYSTEM_ERROR, 0, 10, List.of()));
        assertEquals(ErrorClassifier.UNKNOWN, ErrorClassifier.classify(
                JudgeStatus.WRONG_ANSWER, null, null, List.of()));
        assertEquals(ErrorClassifier.UNKNOWN, ErrorClassifier.classify(
                JudgeStatus.RUNTIME_ERROR, null, null, List.of("NULL_POINTER")));
        assertEquals(ErrorClassifier.UNKNOWN, ErrorClassifier.classify(
                JudgeStatus.WRONG_ANSWER, 5, 0, List.of()));
        assertEquals(ErrorClassifier.UNKNOWN, ErrorClassifier.classify(null, 0, 10, List.of()));
    }

    @Test
    void classificationIsIdempotent() {
        List<String> codes = List.of("NON_ZERO_EXIT", "NULL_POINTER");
        String first = ErrorClassifier.classify(JudgeStatus.RUNTIME_ERROR, 1, 10, codes);
        String second = ErrorClassifier.classify(JudgeStatus.RUNTIME_ERROR, 1, 10, codes);
        assertEquals(first, second);
        assertEquals(ErrorClassifier.NULL_POINTER, first);
        assertEquals(first, ErrorClassifier.classify(JudgeStatus.RUNTIME_ERROR, 1, 10,
                List.of("NULL_POINTER", "NON_ZERO_EXIT")));
    }

    private static String runtime(List<String> reasonCodes) {
        return ErrorClassifier.classify(JudgeStatus.RUNTIME_ERROR, 2, 10, reasonCodes);
    }

    private static String wrongAnswer(int passed, int total) {
        return ErrorClassifier.classify(JudgeStatus.WRONG_ANSWER, passed, total, List.of());
    }
}
