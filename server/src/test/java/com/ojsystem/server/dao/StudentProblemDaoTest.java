package com.ojsystem.server.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.StudentProblemDetail;
import com.ojsystem.common.api.StudentProblemView;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemStatus;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.User;
import com.ojsystem.server.db.Fixtures;
import com.ojsystem.server.student.StudentProblemDao;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 学生题目列表聚合与详情脱敏。 */
class StudentProblemDaoTest extends DaoTestSupport {

    private UserDao userDao;
    private ProblemDao problemDao;
    private SubmissionDao submissionDao;
    private StudentProblemDao studentProblemDao;

    @BeforeEach
    void setUpDaos() {
        userDao = new UserDao(provider);
        problemDao = new ProblemDao(provider);
        submissionDao = new SubmissionDao(provider);
        studentProblemDao = new StudentProblemDao(provider);
    }

    @Test
    void computesPassRateAndMyStatus() {
        User teacher = userDao.insert(Fixtures.user("T1001", Role.TEACHER, null));
        User s1 = userDao.insert(Fixtures.user("S1", Role.STUDENT, "C1"));
        User s2 = userDao.insert(Fixtures.user("S2", Role.STUDENT, "C1"));
        User s3 = userDao.insert(Fixtures.user("S3", Role.STUDENT, "C1"));
        User s4 = userDao.insert(Fixtures.user("S4", Role.STUDENT, "C1"));
        Problem problem = publish(teacher, "A+B", "数组,哈希", "EASY", 2);
        submit(s1, problem, "accepted-1", JudgeStatus.ACCEPTED);
        submit(s1, problem, "accepted-2", JudgeStatus.ACCEPTED);
        submit(s2, problem, "accepted-3", JudgeStatus.ACCEPTED);
        submit(s3, problem, "wrong-1", JudgeStatus.WRONG_ANSWER);
        submit(s4, problem, "wrong-2", JudgeStatus.WRONG_ANSWER);

        List<StudentProblemView> forS1 = studentProblemDao.listPublished(s1.id(), null, null);
        assertEquals(1, forS1.size());
        StudentProblemView item = forS1.get(0);
        assertEquals(0.5, item.passRate(), 0.0001);
        assertEquals(4, item.submittedStudents());
        assertEquals(2, item.passedStudents());
        assertEquals("SOLVED", item.myStatus());

        assertEquals("ATTEMPTED",
                studentProblemDao.listPublished(s3.id(), null, null).get(0).myStatus());

        User fresh = userDao.insert(Fixtures.user("S9", Role.STUDENT, "C1"));
        assertEquals("NOT_STARTED",
                studentProblemDao.listPublished(fresh.id(), null, null).get(0).myStatus());
    }

    @Test
    void passRateIsNullWhenNobodySubmitted() {
        User teacher = userDao.insert(Fixtures.user("T1001", Role.TEACHER, null));
        User student = userDao.insert(Fixtures.user("S1", Role.STUDENT, "C1"));
        publish(teacher, "空题", "数组", "EASY", 1);

        StudentProblemView item =
                studentProblemDao.listPublished(student.id(), null, null).get(0);
        assertNull(item.passRate());
        assertEquals(0, item.submittedStudents());
    }

    @Test
    void filtersByKnowledgeAndDifficultyAndHidesDrafts() {
        User teacher = userDao.insert(Fixtures.user("T1001", Role.TEACHER, null));
        User student = userDao.insert(Fixtures.user("S1", Role.STUDENT, "C1"));
        publish(teacher, "数组题", "数组,哈希", "EASY", 1);
        publish(teacher, "字符串题", "字符串", "HARD", 1);
        Problem draft = new Problem(null, "草稿", "# 草稿", "in", "out", "sample",
                "数组", "EASY", ProblemStatus.DRAFT, null, teacher.id(), null, null);
        problemDao.insert(draft);

        assertEquals(1, studentProblemDao.listPublished(student.id(), "数组", null).size());
        assertEquals(1, studentProblemDao.listPublished(student.id(), null, "HARD").size());
        assertEquals(0, studentProblemDao.listPublished(student.id(), "数组", "HARD").size());
        assertEquals("数组题",
                studentProblemDao.listPublished(student.id(), "数组", "EASY").get(0).title());
        assertTrue(studentProblemDao.listPublished(student.id(), null, null).stream()
                .noneMatch(item -> item.title().equals("草稿")));
    }

    @Test
    void detailOnlyExposesCaseNumberAndVisibility() {
        User teacher = userDao.insert(Fixtures.user("T1001", Role.TEACHER, null));
        Problem problem = publish(teacher, "A+B", "数组", "EASY", 3);

        StudentProblemDetail detail = studentProblemDao.findDetail(problem.id()).orElseThrow();
        assertEquals(1000, detail.timeLimitMs());
        assertEquals(256, detail.memoryLimitMb());
        assertEquals("IMPORTED", detail.dataSource());
        assertEquals(3, detail.cases().size());
        assertFalse(detail.cases().get(0).visible());
        assertEquals(1, detail.cases().get(0).caseNo());

        String json = Json.write(detail);
        assertFalse(json.contains("in-1"));
        assertFalse(json.contains("out-1"));
        assertFalse(json.contains("inputText"));
    }

    @Test
    void draftDetailIsInvisible() {
        User teacher = userDao.insert(Fixtures.user("T1001", Role.TEACHER, null));
        Problem draft = problemDao.insert(new Problem(null, "草稿", "# 草稿", "in", "out",
                "sample", "数组", "EASY", ProblemStatus.DRAFT, null, teacher.id(), null, null));
        assertTrue(studentProblemDao.findDetail(draft.id()).isEmpty());
    }

    private Problem publish(User teacher, String title, String knowledge, String difficulty,
                            int caseCount) {
        Problem problem = problemDao.insert(new Problem(null, title, "# 题面", "输入", "输出",
                "样例", knowledge, difficulty, ProblemStatus.PUBLISHED, null, teacher.id(),
                null, null));
        problemDao.publishVersion(Fixtures.version(problem.id(), teacher.id(), 1, caseCount),
                Fixtures.cases(caseCount), null);
        return problem;
    }

    private void submit(User student, Problem problem, String hash, JudgeStatus status) {
        Problem fresh = problemDao.findById(problem.id()).orElseThrow();
        var submission = submissionDao.insert(Fixtures.submission(
                student.id(), problem.id(), fresh.currentVersionId(), "code-" + hash, hash));
        submissionDao.updateStatus(submission.id(), status, Instant.now());
    }
}
