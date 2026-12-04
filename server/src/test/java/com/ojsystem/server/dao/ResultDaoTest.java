package com.ojsystem.server.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.model.AiAnalysis;
import com.ojsystem.common.model.AnalysisStatus;
import com.ojsystem.common.model.AnalysisType;
import com.ojsystem.common.model.AuditLog;
import com.ojsystem.common.model.CaseResult;
import com.ojsystem.common.model.CaseResultStatus;
import com.ojsystem.common.model.JudgeRecord;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.Submission;
import com.ojsystem.common.model.User;
import com.ojsystem.server.db.DataAccessException;
import com.ojsystem.server.db.Fixtures;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 判题结果落库、AI 分析缓存、审批与审计。 */
class ResultDaoTest extends DaoTestSupport {

    private UserDao userDao;
    private ProblemDao problemDao;
    private SubmissionDao submissionDao;
    private AnalysisDao analysisDao;
    private AdminDao adminDao;

    @BeforeEach
    void setUpDaos() {
        userDao = new UserDao(provider);
        problemDao = new ProblemDao(provider);
        submissionDao = new SubmissionDao(provider);
        analysisDao = new AnalysisDao(provider);
        adminDao = new AdminDao(provider);
    }

    @Test
    void savesJudgeResultAndUpdatesSubmissionStatus() {
        Seed seed = seed();

        JudgeRecord record = submissionDao.saveJudgeResult(
                Fixtures.judgeRecord(seed.submission.id(), seed.version.id()),
                Fixtures.caseResults(2),
                JudgeStatus.ACCEPTED);

        assertNotNull(record.id());
        List<JudgeRecord> records = submissionDao.findJudgeRecords(seed.submission.id());
        assertEquals(1, records.size());
        assertEquals(JudgeStatus.ACCEPTED, records.get(0).overallStatus());
        assertEquals(2, records.get(0).totalCases());

        List<CaseResult> results = submissionDao.findCaseResults(record.id());
        assertEquals(List.of(1, 2), results.stream().map(CaseResult::caseNo).toList());
        assertEquals(CaseResultStatus.PASSED, results.get(0).status());
        assertEquals(record.id(), submissionDao
                .findLatestJudgeRecord(seed.submission.id()).orElseThrow().id());
        assertEquals(JudgeStatus.ACCEPTED,
                submissionDao.findById(seed.submission.id()).orElseThrow().status());
    }

    @Test
    void judgeResultRollsBackWhenCaseNoDuplicated() {
        Seed seed = seed();
        List<CaseResult> duplicated = List.of(
                new CaseResult(null, 0L, 1, CaseResultStatus.PASSED, 10, 5, 8, "NONE"),
                new CaseResult(null, 0L, 1, CaseResultStatus.FAILED, 10, 5, 8, "NONE"));

        assertThrows(DataAccessException.class, () -> submissionDao.saveJudgeResult(
                Fixtures.judgeRecord(seed.submission.id(), seed.version.id()),
                duplicated,
                JudgeStatus.ACCEPTED));

        assertTrue(submissionDao.findJudgeRecords(seed.submission.id()).isEmpty());
        assertEquals(JudgeStatus.QUEUED,
                submissionDao.findById(seed.submission.id()).orElseThrow().status());
    }

    @Test
    void analysisCacheReturnsExistingRecord() {
        Seed seed = seed();
        AiAnalysis draft = new AiAnalysis(null, seed.submission.id(), seed.version.id(),
                "hash-1", AnalysisType.STUDENT_ANALYSIS, "S-1-hash-1", "{\"summary\":\"ok\"}",
                "mock-model", 42, AnalysisStatus.SUCCEEDED, null);

        AiAnalysis saved = analysisDao.save(draft);
        AiAnalysis again = analysisDao.save(draft);

        assertNotNull(saved.id());
        assertEquals(saved.id(), again.id());
        assertEquals(1, analysisDao.findBySubmission(seed.submission.id()).size());
        assertTrue(analysisDao.findByCacheKey("S-1-hash-1").isPresent());
        assertFalse(analysisDao.findByCacheKey("missing").isPresent());
    }

    @Test
    void approvalAndAuditQueries() {
        Seed seed = seed();
        Instant now = Instant.now();

        adminDao.insertApproval(Fixtures.approval(seed.teacher.id(), seed.problem.id(), 1));
        assertEquals(1, adminDao.listApprovals("PROBLEM", seed.problem.id()).size());

        adminDao.insertAudit(new AuditLog(null, seed.teacher.id(), "PROBLEM_PUBLISHED",
                "PROBLEM", String.valueOf(seed.problem.id()), "127.0.0.1", "发布题目", now));
        adminDao.insertAudit(new AuditLog(null, null, "LOGIN_FAILED",
                "USER", "20230001", "127.0.0.1", "密码错误", now));

        assertEquals(1, adminDao
                .findAuditByUser(seed.teacher.id(), Instant.EPOCH, now.plusSeconds(5), 10).size());
        assertEquals(1, adminDao
                .findAuditByAction("PROBLEM_PUBLISHED", Instant.EPOCH, now.plusSeconds(5), 10)
                .size());
        assertEquals(1, adminDao
                .findAuditByAction("LOGIN_FAILED", Instant.EPOCH, now.plusSeconds(5), 10).size());
        assertEquals(0, adminDao
                .findAuditByAction("USER_CREATED", Instant.EPOCH, now.plusSeconds(5), 10).size());
        assertEquals(2, adminDao.countAudit());
    }

    private Seed seed() {
        User teacher = userDao.insert(Fixtures.user("T1001", Role.TEACHER, null));
        User student = userDao.insert(Fixtures.user("20230001", Role.STUDENT, "计算机2301"));
        Problem problem = problemDao.insert(Fixtures.problem(teacher.id(), "A+B"));
        ProblemVersion version = problemDao.publishVersion(
                Fixtures.version(problem.id(), teacher.id(), 1, 2),
                Fixtures.cases(2), null);
        Submission submission = submissionDao.insert(Fixtures.submission(
                student.id(), problem.id(), version.id(), "code", "hash-1"));
        return new Seed(teacher, student, problem, version, submission);
    }

    private record Seed(User teacher, User student, Problem problem, ProblemVersion version,
                        Submission submission) {
    }
}
