package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.StudentProblemView;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.User;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.ServerContext;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.student.StudentTestSupport;
import com.ojsystem.server.student.StudentTestSupport.Account;
import com.ojsystem.server.testing.AuthTestSupport;
import com.ojsystem.server.testing.HttpTestSupport;
import java.net.http.HttpResponse;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** FR-S-02 题目列表与检索。 */
class FR_S_02_ProblemListIT {

    private ConnectionProvider provider;
    private ServerContext context;
    private ApiServer server;
    private Account teacher;
    private Account student;
    private Account other;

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
        other = StudentTestSupport.createAndLogin(provider, server.port(), "S2", Role.STUDENT);
        AuthTestSupport.createUser(provider, "S3", Role.STUDENT, "计科2401", true);
        AuthTestSupport.createUser(provider, "S4", Role.STUDENT, "计科2401", true);
    }

    @AfterEach
    void tearDown() {
        server.stop();
    }

    @Test
    void t02_1_listsPublishedFieldsAndStatuses() throws Exception {
        Problem arrays = StudentTestSupport.publishProblem(provider, teacher.id(), "两数之和",
                "数组,哈希", "EASY", 2);
        Problem strings = StudentTestSupport.publishProblem(provider, teacher.id(), "字符串反转",
                "字符串", "HARD", 1);
        StudentTestSupport.publishProblem(provider, teacher.id(), "空题", "数组", "EASY", 1);

        User s3 = new com.ojsystem.server.dao.UserDao(provider)
                .findByAccount("S3").orElseThrow();
        User s4 = new com.ojsystem.server.dao.UserDao(provider)
                .findByAccount("S4").orElseThrow();
        StudentTestSupport.submit(provider, student.id(), arrays, "a-wa", JudgeStatus.WRONG_ANSWER);
        StudentTestSupport.submit(provider, student.id(), arrays, "a-ac", JudgeStatus.ACCEPTED);
        StudentTestSupport.submit(provider, other.id(), arrays, "b-ac", JudgeStatus.ACCEPTED);
        StudentTestSupport.submit(provider, s3.id(), arrays, "c-wa", JudgeStatus.WRONG_ANSWER);
        StudentTestSupport.submit(provider, s4.id(), arrays, "d-wa", JudgeStatus.WRONG_ANSWER);

        List<StudentProblemView> items = list(student.token(), "");
        assertEquals(3, items.size());
        StudentProblemView arraysView = find(items, arrays.id());
        assertEquals(0.5, arraysView.passRate(), 0.0001);
        assertEquals(4, arraysView.submittedStudents());
        assertEquals(2, arraysView.passedStudents());
        assertEquals("SOLVED", arraysView.myStatus());
        assertEquals("EASY", arraysView.difficulty());

        StudentProblemView stringsView = find(items, strings.id());
        assertNull(stringsView.passRate());
        assertEquals("NOT_STARTED", stringsView.myStatus());
        assertNotNull(stringsView.title());
    }

    @Test
    void t02_2_zeroSubmittersShowNullPassRate() throws Exception {
        Problem problem = StudentTestSupport.publishProblem(provider, teacher.id(), "无人提交",
                "数组", "EASY", 1);
        StudentProblemView view = find(list(student.token(), ""), problem.id());
        assertNull(view.passRate());
        assertEquals(0, view.submittedStudents());
    }

    @Test
    void t02_3_combinesFilters() throws Exception {
        Problem arrays = StudentTestSupport.publishProblem(provider, teacher.id(), "数组题",
                "数组,哈希", "EASY", 1);
        StudentTestSupport.publishProblem(provider, teacher.id(), "字符串题", "字符串", "HARD", 1);
        Problem untouched = StudentTestSupport.publishProblem(provider, teacher.id(), "未开始数组题",
                "数组", "EASY", 1);
        StudentTestSupport.submit(provider, student.id(), arrays, "h1", JudgeStatus.ACCEPTED);

        assertEquals(2, list(student.token(), "?knowledge=数组").size());
        assertEquals(1, list(student.token(), "?difficulty=HARD").size());
        assertEquals(1, list(student.token(), "?status=SOLVED").size());
        List<StudentProblemView> combined =
                list(student.token(), "?knowledge=数组&status=NOT_STARTED");
        assertEquals(1, combined.size());
        assertEquals(untouched.id(), combined.get(0).id());
    }

    @Test
    void t02_4_emptyResultIsEmptyList() throws Exception {
        StudentTestSupport.publishProblem(provider, teacher.id(), "数组题", "数组", "EASY", 1);
        assertTrue(list(student.token(), "?knowledge=不存在的标签").isEmpty());
    }

    @Test
    void t02_5_myStatusIsPerStudent() throws Exception {
        Problem problem = StudentTestSupport.publishProblem(provider, teacher.id(), "数组题",
                "数组", "EASY", 1);
        StudentTestSupport.submit(provider, student.id(), problem, "a-wa", JudgeStatus.WRONG_ANSWER);
        StudentTestSupport.submit(provider, other.id(), problem, "b-ac", JudgeStatus.ACCEPTED);

        assertEquals("ATTEMPTED",
                find(list(student.token(), ""), problem.id()).myStatus());
        assertEquals("SOLVED",
                find(list(other.token(), ""), problem.id()).myStatus());
    }

    @Test
    void teacherCannotUseStudentApi() throws Exception {
        HttpResponse<String> response = HttpTestSupport.get(server.port(),
                "/api/student/problems", teacher.token());
        assertEquals(403, response.statusCode());
        assertEquals("AUTH_FORBIDDEN", StudentTestSupport.errorCode(response));
    }

    private List<StudentProblemView> list(String token, String query) throws Exception {
        HttpResponse<String> response = HttpTestSupport.get(server.port(),
                "/api/student/problems" + query, token);
        assertEquals(200, response.statusCode(), response.body());
        return Arrays.asList(Json.read(response.body(), StudentProblemView[].class));
    }

    private static StudentProblemView find(List<StudentProblemView> items, long id) {
        return items.stream().filter(item -> item.id() == id).findFirst().orElseThrow();
    }
}
