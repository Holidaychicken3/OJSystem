package com.ojsystem.server.teacher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.CaseFilePayload;
import com.ojsystem.common.model.TestCase;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.Test;

class TestCaseImportValidatorTest {

    private final TestCaseImportValidator validator = new TestCaseImportValidator();

    private static CaseFilePayload file(String name, String content) {
        return new CaseFilePayload(name, Base64.getEncoder()
                .encodeToString(content.getBytes(StandardCharsets.UTF_8)));
    }

    private static CaseFilePayload bytes(String name, byte[] content) {
        return new CaseFilePayload(name, Base64.getEncoder().encodeToString(content));
    }

    @Test
    void importsThreePairsInCaseOrder() {
        List<TestCase> cases = validator.validate(List.of(
                file("case3.in", "3"), file("case3.out", "30"),
                file("case1.in", "1"), file("case1.out", "10"),
                file("case2.in", "2"), file("case2.out", "20")));
        assertEquals(3, cases.size());
        assertEquals(1, cases.get(0).caseNo());
        assertEquals("10", cases.get(0).expectedOutput());
        assertEquals(3, cases.get(2).caseNo());
        assertTrue(cases.get(0).inputHash().matches("[0-9a-f]{64}"));
    }

    @Test
    void reportsMissingOutput() {
        ImportValidationException exception = assertThrows(ImportValidationException.class,
                () -> validator.validate(List.of(
                        file("case1.in", "1"), file("case1.out", "10"),
                        file("case3.in", "3"))));
        assertTrue(exception.getMessage().contains("缺失：case3.out"));
        assertTrue(exception.issues().stream().anyMatch(issue -> "MISSING_PAIR".equals(issue.code())));
    }

    @Test
    void reportsExtraOutput() {
        ImportValidationException exception = assertThrows(ImportValidationException.class,
                () -> validator.validate(List.of(
                        file("case1.in", "1"), file("case1.out", "10"),
                        file("case4.out", "40"))));
        assertTrue(exception.getMessage().contains("多余：case4.out"));
    }

    @Test
    void rejectsEmptyFile() {
        ImportValidationException exception = assertThrows(ImportValidationException.class,
                () -> validator.validate(List.of(file("case1.in", ""), file("case1.out", "1"))));
        assertTrue(exception.issues().stream().anyMatch(issue -> "EMPTY_FILE".equals(issue.code())));
    }

    @Test
    void rejectsInvalidNames() {
        for (String name : List.of("1.txt", "case01.in", "case 1.in", "case-1.in")) {
            ImportValidationException exception = assertThrows(ImportValidationException.class,
                    () -> validator.validate(List.of(file(name, "1"), file("case1.out", "1"))));
            assertTrue(exception.issues().stream()
                    .anyMatch(issue -> "NAME_INVALID".equals(issue.code())), name);
        }
    }

    @Test
    void rejectsPathTraversal() {
        ImportValidationException exception = assertThrows(ImportValidationException.class,
                () -> validator.validate(List.of(file("../case1.in", "1"),
                        file("case1.out", "1"))));
        assertTrue(exception.issues().stream().anyMatch(issue -> "NAME_INVALID".equals(issue.code())));
    }

    @Test
    void rejectsNonUtf8Content() {
        ImportValidationException exception = assertThrows(ImportValidationException.class,
                () -> validator.validate(List.of(bytes("case1.in",
                                new byte[]{(byte) 0xff, (byte) 0xfe}),
                        file("case1.out", "1"))));
        assertTrue(exception.issues().stream()
                .anyMatch(issue -> "ENCODING_INVALID".equals(issue.code())));
    }

    @Test
    void rejectsOversizedFile() {
        byte[] large = new byte[TestCaseImportValidator.MAX_FILE_BYTES + 1];
        java.util.Arrays.fill(large, (byte) 'a');
        ImportValidationException exception = assertThrows(ImportValidationException.class,
                () -> validator.validate(List.of(bytes("case1.in", large),
                        file("case1.out", "1"))));
        assertTrue(exception.issues().stream().anyMatch(issue -> "TOO_LARGE".equals(issue.code())));
    }

    @Test
    void rejectsMoreThanFiftyCases() {
        List<CaseFilePayload> files = new ArrayList<>();
        for (int i = 1; i <= 51; i++) {
            files.add(file("case" + i + ".in", "in-" + i));
            files.add(file("case" + i + ".out", "out-" + i));
        }
        ImportValidationException exception = assertThrows(ImportValidationException.class,
                () -> validator.validate(files));
        assertTrue(exception.issues().stream()
                .anyMatch(issue -> "TOO_MANY_CASES".equals(issue.code())));
    }
}
