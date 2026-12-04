package com.ojsystem.server.judge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.ojsystem.common.api.ErrorCode;
import com.ojsystem.common.api.SubmitResponse;
import com.ojsystem.common.api.SubmissionResultResponse;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.Submission;
import com.ojsystem.common.model.User;
import com.ojsystem.server.dao.ProblemDao;
import com.ojsystem.server.dao.SubmissionDao;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.http.ApiException;
import java.time.Clock;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SubmissionServiceTest {

    private static final String VALID_CODE =
            "public class Main { public static void main(String[] a) { System.out.println(3); } }";

    private ConnectionProvider provider;
    private SubmissionService service;
    private User student;
    private Problem problem;

    @BeforeAll
    static void prepare() {
        TestDatabase.prepare();
    }

    @BeforeEach
    void setUp() {
        TestDatabase.clearData();
        provider = TestDatabase.provider();
        student = JudgeTestSupport.student(provider, "2026001");
        problem = JudgeTestSupport.problem(provider, student.id(), "A+B");
        JudgeTestSupport.version(provider, problem.id(), student.id(), 1000, 256,
                "builtin:exact", List.<String[]>of(new String[]{"1 2", "3"}));
        service = new SubmissionService(new SubmissionDao(provider), new ProblemDao(provider),
                Clock.systemUTC());
    }

    @Test
    void submitCreatesQueuedSubmission() {
        SubmitResponse response = service.submit(student.id(), problem.id(), VALID_CODE);
        assertEquals("QUEUED", response.status());
        Submission stored = new SubmissionDao(provider).findById(response.submissionId()).orElseThrow();
        assertEquals("QUEUED", stored.status().name());
        assertEquals(JudgeTestSupport.sha256(VALID_CODE), stored.codeHash());
        assertEquals("java", stored.language());
    }

    @Test
    void rejectsEmptyCode() {
        assertEquals(ErrorCode.SUBMIT_EMPTY_CODE,
                assertThrows(ApiException.class,
                        () -> service.submit(student.id(), problem.id(), "  \n ")).code());
    }

    @Test
    void rejectsOversizedCode() {
        String tooLarge = VALID_CODE + " ".repeat(SubmissionService.MAX_CODE_BYTES);
        assertEquals(ErrorCode.SUBMIT_TOO_LARGE,
                assertThrows(ApiException.class,
                        () -> service.submit(student.id(), problem.id(), tooLarge)).code());
    }

    @Test
    void rejectsBinaryAndPackageSource() {
        assertEquals(ErrorCode.SUBMIT_INVALID_SOURCE,
                assertThrows(ApiException.class,
                        () -> service.submit(student.id(), problem.id(), "abc\0def")).code());
        assertEquals(ErrorCode.SUBMIT_INVALID_SOURCE,
                assertThrows(ApiException.class,
                        () -> service.submit(student.id(), problem.id(),
                                "package demo; public class Main {}")).code());
    }

    @Test
    void rejectsDuplicateWithinTenSeconds() {
        service.submit(student.id(), problem.id(), VALID_CODE);
        assertEquals(ErrorCode.SUBMIT_DUPLICATE,
                assertThrows(ApiException.class,
                        () -> service.submit(student.id(), problem.id(), VALID_CODE)).code());
    }

    @Test
    void rejectsUnknownProblemAndSubmission() {
        assertEquals(ErrorCode.PROBLEM_NOT_FOUND,
                assertThrows(ApiException.class,
                        () -> service.submit(student.id(), 999_999L, VALID_CODE)).code());
        assertEquals(ErrorCode.SUBMISSION_NOT_FOUND,
                assertThrows(ApiException.class,
                        () -> service.result(student.id(), 999_999L)).code());
    }

    @Test
    void resultIsVisibleToOwnerOnly() {
        SubmitResponse response = service.submit(student.id(), problem.id(), VALID_CODE);
        SubmissionResultResponse result = service.result(student.id(), response.submissionId());
        assertEquals("QUEUED", result.status());
        assertEquals(0, result.cases().size());

        User other = JudgeTestSupport.student(provider, "2026002");
        assertEquals(ErrorCode.SUBMISSION_NOT_FOUND,
                assertThrows(ApiException.class,
                        () -> service.result(other.id(), response.submissionId())).code());
    }
}
