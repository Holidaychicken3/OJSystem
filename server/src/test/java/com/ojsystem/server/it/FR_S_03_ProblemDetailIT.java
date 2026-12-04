package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.StudentProblemDetail;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemStatus;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.TestCase;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.ServerContext;
import com.ojsystem.server.dao.ProblemDao;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.student.StudentTestSupport;
import com.ojsystem.server.student.StudentTestSupport.Account;
import com.ojsystem.server.testing.HttpTestSupport;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** FR-S-03 题面与样例查看。 */
class FR_S_03_ProblemDetailIT {

    private ConnectionProvider provider;
    private ServerContext context;
    private ApiServer server;
    private Account teacher;
    private Account student;

    @BeforeAll
    static void prepare() {
        TestDatabase.prepare();
    }

    @BeforeEach
    void setUp() throws Exception {
        TestDatabase.clearData();
        provider = TestDatabase.provider();
        context = StudentTestSupport.context(provider);
        server = StudentTestSupport.start(context);
        teacher = StudentTestSupport.createAndLogin(provider, server.port(), "T1001", Role.TEACHER);
        student = StudentTestSupport.createAndLogin(provider, server.port(), "S1", Role.STUDENT);
    }

    @AfterEach
    void tearDown() {
        server.stop();
    }

    @Test
    void t03_1_and_t03_2_detailFieldsAndNoHiddenData() throws Exception {
        Problem problem = StudentTestSupport.publishProblemWithCases(provider, teacher.id(),
                "隐藏用例题", "数组", "EASY", List.of(
                        new TestCase(null, 0, 1, "hidden-input-1", "hidden-output-1", null,
                                "in-hash-1", "out-hash-1"),
                        new TestCase(null, 0, 2, "hidden-input-2", "hidden-output-2", null,
                                "in-hash-2", "out-hash-2")));

        HttpResponse<String> response = HttpTestSupport.get(server.port(),
                "/api/student/problems/" + problem.id(), student.token());
        assertEquals(200, response.statusCode(), response.body());

        StudentProblemDetail detail = Json.read(response.body(), StudentProblemDetail.class);
        assertEquals("隐藏用例题", detail.title());
        assertTrue(detail.statementMd().contains("题面"));
        assertEquals("输入说明", detail.inputSpec());
        assertEquals("输出说明", detail.outputSpec());
        assertEquals(1000, detail.timeLimitMs());
        assertEquals(256, detail.memoryLimitMb());
        assertEquals("IMPORTED", detail.dataSource());
        assertEquals(2, detail.cases().size());
        assertEquals(1, detail.cases().get(0).caseNo());
        assertFalse(detail.cases().get(0).visible());

        assertFalse(response.body().contains("hidden-input"));
        assertFalse(response.body().contains("hidden-output"));
        assertFalse(response.body().contains("in-hash"));
    }

    @Test
    void t03_4_draftIsInvisible() throws Exception {
        ProblemDao problemDao = new ProblemDao(provider);
        Problem draft = problemDao.insert(new Problem(null, "草稿题", "# 草稿", "in", "out",
                "sample", "数组", "EASY", ProblemStatus.DRAFT, null, teacher.id(), null, null));

        HttpResponse<String> response = HttpTestSupport.get(server.port(),
                "/api/student/problems/" + draft.id(), student.token());
        assertEquals(404, response.statusCode());
        assertEquals("PROBLEM_NOT_FOUND", StudentTestSupport.errorCode(response));

        HttpResponse<String> list = HttpTestSupport.get(server.port(),
                "/api/student/problems", student.token());
        assertFalse(list.body().contains("草稿题"));
    }

    @Test
    void teacherCannotReadStudentDetail() throws Exception {
        Problem problem = StudentTestSupport.publishProblem(provider, teacher.id(), "题",
                "数组", "EASY", 1);
        HttpResponse<String> response = HttpTestSupport.get(server.port(),
                "/api/student/problems/" + problem.id(), teacher.token());
        assertEquals(403, response.statusCode());
    }
}
