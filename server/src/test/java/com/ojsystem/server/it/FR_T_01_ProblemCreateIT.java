package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.ProblemUpsertRequest;
import com.ojsystem.common.api.ProblemView;
import com.ojsystem.common.api.SubmitRequest;
import com.ojsystem.common.model.Role;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.teacher.TeacherTestSupport;
import com.ojsystem.server.testing.HttpTestSupport;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** FR-T-01 题目创建：字段校验、草稿不可提交、教师隔离。 */
class FR_T_01_ProblemCreateIT {

    private ConnectionProvider provider;
    private ApiServer server;
    private TeacherTestSupport.Account teacher;
    private TeacherTestSupport.Account otherTeacher;

    @BeforeAll
    static void prepareDatabase() {
        TestDatabase.prepare();
    }

    @BeforeEach
    void setUp() throws Exception {
        TestDatabase.clearData();
        provider = TestDatabase.provider();
        server = TeacherTestSupport.start(provider);
        teacher = TeacherTestSupport.createAndLogin(provider, server.port(), "T1001", Role.TEACHER);
        otherTeacher = TeacherTestSupport.createAndLogin(provider, server.port(), "T1002",
                Role.TEACHER);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    private ProblemView createProblem() throws Exception {
        HttpResponse<String> response = HttpTestSupport.post(server.port(),
                "/api/teacher/problems", teacher.token(),
                TeacherTestSupport.problem("两数之和"));
        assertEquals(200, response.statusCode(), response.body());
        return TeacherTestSupport.body(response, ProblemView.class);
    }

    @Test
    void t01_1_shouldCreateDraftProblem() throws Exception {
        ProblemView view = createProblem();
        assertTrue(view.id() > 0);
        assertEquals("DRAFT", view.status());
        assertEquals("两数之和", view.title());
        assertEquals(teacher.id(), view.createdBy());
        assertEquals(null, view.currentVersionId());
        assertTrue(view.createdAtMillis() > 0);
    }

    @Test
    void t01_2_shouldRejectInvalidFields() throws Exception {
        ProblemUpsertRequest blankTitle = new ProblemUpsertRequest(" ", "题面", "输入", "输出",
                "样例", "标签", "EASY");
        assertEquals(400, HttpTestSupport.post(server.port(), "/api/teacher/problems",
                teacher.token(), blankTitle).statusCode());

        ProblemUpsertRequest longTitle = new ProblemUpsertRequest("x".repeat(101), "题面", "输入",
                "输出", "样例", "标签", "EASY");
        assertEquals(400, HttpTestSupport.post(server.port(), "/api/teacher/problems",
                teacher.token(), longTitle).statusCode());

        ProblemUpsertRequest noKnowledge = new ProblemUpsertRequest("标题", "题面", "输入", "输出",
                "样例", "", "EASY");
        HttpResponse<String> response = HttpTestSupport.post(server.port(),
                "/api/teacher/problems", teacher.token(), noKnowledge);
        assertEquals(200, response.statusCode());
        assertEquals("", TeacherTestSupport.body(response, ProblemView.class).knowledgePoints());
    }

    @Test
    void t01_4_draftShouldNotBeSubmittable() throws Exception {
        ProblemView problem = createProblem();
        TeacherTestSupport.Account student = TeacherTestSupport.createAndLogin(provider,
                server.port(), "S1001", Role.STUDENT);
        HttpResponse<String> response = HttpTestSupport.post(server.port(), "/api/submissions",
                student.token(), new SubmitRequest(problem.id(), "public class Main {}"));
        assertEquals(404, response.statusCode(), response.body());
    }

    @Test
    void t01_5_otherTeacherCannotEditProblem() throws Exception {
        ProblemView problem = createProblem();
        HttpResponse<String> response = HttpTestSupport.put(server.port(),
                "/api/teacher/problems/" + problem.id(), otherTeacher.token(),
                TeacherTestSupport.problem("被篡改"));
        assertEquals(403, response.statusCode());
        assertEquals("AUTH_FORBIDDEN", TeacherTestSupport.errorCode(response));
    }

    @Test
    void nonTeacherCannotUseTeacherApi() throws Exception {
        TeacherTestSupport.Account student = TeacherTestSupport.createAndLogin(provider,
                server.port(), "S1002", Role.STUDENT);
        HttpResponse<String> response = HttpTestSupport.get(server.port(),
                "/api/teacher/problems", student.token());
        assertEquals(403, response.statusCode());
        assertEquals("AUTH_FORBIDDEN", TeacherTestSupport.errorCode(response));
    }
}
