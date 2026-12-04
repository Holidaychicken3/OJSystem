package com.ojsystem.server.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.Submission;
import com.ojsystem.common.model.User;
import com.ojsystem.server.dao.SubmissionDao.StatusEventRow;
import com.ojsystem.server.db.Fixtures;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 判题状态出站事件：与状态写入同事务、顺序与恢复语义。 */
class SubmissionEventDaoTest extends DaoTestSupport {

    private UserDao userDao;
    private ProblemDao problemDao;
    private SubmissionDao submissionDao;

    @BeforeEach
    void setUpDaos() {
        userDao = new UserDao(provider);
        problemDao = new ProblemDao(provider);
        submissionDao = new SubmissionDao(provider);
    }

    @Test
    void appendsEventForEachStatusWrite() {
        Seed seed = seed();
        long submissionId = seed.submission.id();

        submissionDao.updateStatusIfCurrent(submissionId, JudgeStatus.QUEUED,
                JudgeStatus.COMPILING, Instant.now());
        submissionDao.updateStatus(submissionId, JudgeStatus.RUNNING, Instant.now());
        submissionDao.saveJudgeResult(
                Fixtures.judgeRecord(submissionId, seed.version.id()),
                Fixtures.caseResults(2), JudgeStatus.ACCEPTED);

        List<StatusEventRow> rows = submissionDao.readStatusEventsAfter(0, 100);
        assertEquals(List.of("COMPILING", "RUNNING", "ACCEPTED"),
                rows.stream().map(StatusEventRow::status).toList());
        assertTrue(rows.stream().allMatch(row -> row.studentId() == seed.student.id()));
        assertTrue(rows.stream().allMatch(row -> row.problemId() == seed.problem.id()));
    }

    @Test
    void cursorOnlyReturnsNewerEvents() {
        Seed seed = seed();
        submissionDao.updateStatus(seed.submission.id(), JudgeStatus.RUNNING, Instant.now());
        long first = submissionDao.maxStatusEventId();
        submissionDao.updateStatus(seed.submission.id(), JudgeStatus.ACCEPTED, Instant.now());

        List<StatusEventRow> rows = submissionDao.readStatusEventsAfter(first, 100);
        assertEquals(1, rows.size());
        assertEquals("ACCEPTED", rows.get(0).status());
    }

    @Test
    void recoveryRequoteDoesNotAppendEvents() {
        Seed seed = seed();
        submissionDao.updateStatus(seed.submission.id(), JudgeStatus.RUNNING, Instant.now());
        long before = submissionDao.maxStatusEventId();

        submissionDao.resetInFlightToQueued(Instant.now());

        assertEquals(before, submissionDao.maxStatusEventId());
        assertEquals(JudgeStatus.QUEUED,
                submissionDao.findById(seed.submission.id()).orElseThrow().status());
    }

    private Seed seed() {
        User teacher = userDao.insert(Fixtures.user("T1001", Role.TEACHER, null));
        User student = userDao.insert(Fixtures.user("20230001", Role.STUDENT, "计算机2301"));
        Problem problem = problemDao.insert(Fixtures.problem(teacher.id(), "A+B"));
        ProblemVersion version = problemDao.publishVersion(
                Fixtures.version(problem.id(), teacher.id(), 1, 2), Fixtures.cases(2), null);
        Submission submission = submissionDao.insert(Fixtures.submission(
                student.id(), problem.id(), version.id(), "code", "hash-1"));
        return new Seed(student, problem, version, submission);
    }

    private record Seed(User student, Problem problem, ProblemVersion version,
                        Submission submission) {
    }
}
