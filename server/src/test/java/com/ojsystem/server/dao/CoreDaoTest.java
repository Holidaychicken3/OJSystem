package com.ojsystem.server.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.model.DataSourceType;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.Submission;
import com.ojsystem.common.model.TestCase;
import com.ojsystem.common.model.User;
import com.ojsystem.server.db.DataAccessException;
import com.ojsystem.server.db.Fixtures;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 用户、题目、版本、用例与提交的核心读写。 */
class CoreDaoTest extends DaoTestSupport {

    private UserDao userDao;
    private ProblemDao problemDao;
    private SubmissionDao submissionDao;
    private AdminDao adminDao;

    @BeforeEach
    void setUpDaos() {
        userDao = new UserDao(provider);
        problemDao = new ProblemDao(provider);
        submissionDao = new SubmissionDao(provider);
        adminDao = new AdminDao(provider);
    }

    @Test
    void insertsAndFindsUsers() {
        User teacher = userDao.insert(Fixtures.user("T1001", Role.TEACHER, null));
        User student = userDao.insert(Fixtures.user("20230001", Role.STUDENT, "计算机2301"));

        assertNotNull(teacher.id());
        assertEquals(Role.TEACHER, userDao.findById(teacher.id()).orElseThrow().role());
        assertEquals("姓名-20230001",
                userDao.findByAccount("20230001").orElseThrow().displayName());
        assertEquals(1, userDao.findByClassName("计算机2301").size());
        assertEquals(2, userDao.count());

        assertTrue(userDao.updatePasswordHash(student.id(), "hash-new"));
        assertEquals("hash-new", userDao.findById(student.id()).orElseThrow().passwordHash());

        assertTrue(userDao.setEnabled(student.id(), false));
        assertFalse(userDao.findById(student.id()).orElseThrow().enabled());
    }

    @Test
    void publishesVersionWithCasesAndApproval() {
        User teacher = userDao.insert(Fixtures.user("T1001", Role.TEACHER, null));
        Problem problem = problemDao.insert(Fixtures.problem(teacher.id(), "A+B"));

        ProblemVersion version = problemDao.publishVersion(
                Fixtures.version(problem.id(), teacher.id(), 1, 3),
                Fixtures.cases(3),
                Fixtures.approval(teacher.id(), problem.id(), 1));

        assertNotNull(version.id());
        Problem reloaded = problemDao.findById(problem.id()).orElseThrow();
        assertEquals(version.id(), reloaded.currentVersionId());
        assertEquals(3, problemDao.countTestCases(version.id()));
        List<TestCase> cases = problemDao.listTestCases(version.id());
        assertEquals(List.of(1, 2, 3), cases.stream().map(TestCase::caseNo).toList());
        assertEquals(DataSourceType.IMPORTED, cases.get(0).source());
        assertEquals("in-1", cases.get(0).inputHash());

        assertEquals(version.id(), problemDao.findVersionByProblemAndNo(problem.id(), 1)
                .orElseThrow().id());
        assertEquals(1, problemDao.listVersionsByProblem(problem.id()).size());
        assertEquals(1, adminDao.listApprovals("PROBLEM", problem.id()).size());

        assertTrue(problemDao.markVersionConfirmed(version.id(), teacher.id(), Instant.now()));
        assertEquals(teacher.id(),
                problemDao.findVersionById(version.id()).orElseThrow().confirmedBy());
    }

    @Test
    void publishVersionRollsBackWhenCaseNoDuplicated() {
        User teacher = userDao.insert(Fixtures.user("T1001", Role.TEACHER, null));
        Problem problem = problemDao.insert(Fixtures.problem(teacher.id(), "A+B"));
        List<TestCase> duplicated = List.of(
                new TestCase(null, 0L, 1, "1", "1", DataSourceType.IMPORTED, null, null),
                new TestCase(null, 0L, 1, "2", "2", DataSourceType.IMPORTED, null, null));

        assertThrows(DataAccessException.class, () -> problemDao.publishVersion(
                Fixtures.version(problem.id(), teacher.id(), 1, 2),
                duplicated,
                Fixtures.approval(teacher.id(), problem.id(), 1)));

        assertNull(problemDao.findById(problem.id()).orElseThrow().currentVersionId());
        assertTrue(problemDao.listVersionsByProblem(problem.id()).isEmpty());
        assertTrue(adminDao.listApprovals("PROBLEM", problem.id()).isEmpty());
    }

    @Test
    void duplicateSubmissionDetectionUsesTimeWindow() {
        User teacher = userDao.insert(Fixtures.user("T1001", Role.TEACHER, null));
        User student = userDao.insert(Fixtures.user("20230001", Role.STUDENT, "计算机2301"));
        Problem problem = problemDao.insert(Fixtures.problem(teacher.id(), "A+B"));
        ProblemVersion version = problemDao.publishVersion(
                Fixtures.version(problem.id(), teacher.id(), 1, 2),
                Fixtures.cases(2), null);

        Instant now = Instant.now();
        Submission submission = submissionDao.insert(new Submission(
                null, student.id(), problem.id(), version.id(), "code", "hash-1", "java",
                JudgeStatus.QUEUED, now, now));

        assertTrue(submissionDao.existsDuplicate(
                student.id(), problem.id(), "hash-1", now.minusSeconds(5)));
        assertFalse(submissionDao.existsDuplicate(
                student.id(), problem.id(), "hash-1", now.plusSeconds(1)));
        assertFalse(submissionDao.existsDuplicate(
                student.id(), problem.id(), "hash-2", now.minusSeconds(5)));

        assertEquals(submission.id(), submissionDao
                .findLatestByStudentAndProblem(student.id(), problem.id()).orElseThrow().id());
        assertTrue(submissionDao.updateStatus(submission.id(), JudgeStatus.ACCEPTED, Instant.now()));
        assertEquals(JudgeStatus.ACCEPTED,
                submissionDao.findById(submission.id()).orElseThrow().status());
        assertEquals(1, submissionDao.findByStudent(student.id(), 10, 0).size());
        assertEquals(1, submissionDao.findByProblem(problem.id()).size());
        assertEquals(1, submissionDao.findByStatus(JudgeStatus.ACCEPTED).size());
    }
}
