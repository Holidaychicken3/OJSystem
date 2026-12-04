package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.CheckResultView;
import com.ojsystem.common.api.CreateVersionRequest;
import com.ojsystem.common.api.ImportCasesRequest;
import com.ojsystem.common.api.ProblemView;
import com.ojsystem.common.api.VersionView;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.ScriptInfo;
import com.ojsystem.common.model.ScriptRole;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.dao.ProblemDao;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.teacher.TeacherTestSupport;
import com.ojsystem.server.testing.HttpTestSupport;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** FR-T-04 校验器一致性检查（导入模式）。 */
class FR_T_04_CheckerConsistencyIT {

    private static final String ACCEPT_ALL = """
            public class Checker {
              public static void main(String[] args) { System.exit(0); }
            }
            """;
    private static final String REJECT_CASE_2 = """
            public class Checker {
              public static void main(String[] args) throws Exception {
                String expected = java.nio.file.Files.readString(
                    java.nio.file.Path.of(args[2])).trim();
                System.exit("9".equals(expected) ? 1 : 0);
              }
            }
            """;
    private static final String SLOW = """
            public class Checker {
              public static void main(String[] args) throws Exception {
                Thread.sleep(11_000);
                System.exit(0);
              }
            }
            """;

    private ConnectionProvider provider;
    private ApiServer server;
    private TeacherTestSupport.Account teacher;
    private VersionView version;

    @BeforeAll
    static void prepareDatabase() {
        TestDatabase.prepare();
    }

    @BeforeEach
    void setUp() throws Exception {
        TestDatabase.clearData();
        provider = TestDatabase.provider();
        server = TeacherTestSupport.start(provider);
        teacher = TeacherTestSupport.createAndLogin(provider, server.port(), "T4001", Role.TEACHER);
        ProblemView problem = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems", teacher.token(),
                TeacherTestSupport.problem("一致性测试")), ProblemView.class);
        version = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems/" + problem.id() + "/versions", teacher.token(),
                new CreateVersionRequest("IMPORTED")), VersionView.class);
        importThreeCases();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    private void importThreeCases() throws Exception {
        HttpResponse<String> response = HttpTestSupport.post(server.port(),
                "/api/teacher/versions/" + version.id() + "/cases/import", teacher.token(),
                new ImportCasesRequest(List.of(
                        TeacherTestSupport.caseFile("case1.in", "1 2"),
                        TeacherTestSupport.caseFile("case1.out", "3"),
                        TeacherTestSupport.caseFile("case2.in", "4 5"),
                        TeacherTestSupport.caseFile("case2.out", "9"),
                        TeacherTestSupport.caseFile("case3.in", "7 8"),
                        TeacherTestSupport.caseFile("case3.out", "15"))));
        assertEquals(200, response.statusCode(), response.body());
    }

    private HttpResponse<String> uploadChecker(String source) throws Exception {
        return HttpTestSupport.put(server.port(),
                "/api/teacher/versions/" + version.id() + "/scripts/checker", teacher.token(),
                TeacherTestSupport.script("Checker.java", source));
    }

    private HttpResponse<String> check() throws Exception {
        return HttpTestSupport.post(server.port(),
                "/api/teacher/versions/" + version.id() + "/checker-check", teacher.token(), null);
    }

    @Test
    void t04_1_shouldPassWhenCheckerAcceptsAll() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        assertEquals(200, uploadChecker(ACCEPT_ALL).statusCode());
        HttpResponse<String> response = check();
        assertEquals(200, response.statusCode(), response.body());
        CheckResultView result = TeacherTestSupport.body(response, CheckResultView.class);
        assertTrue(result.passed());
        assertEquals(3, result.total());
        assertEquals(0, result.failed());
        assertTrue(result.checkedAtMillis() > 0);
    }

    @Test
    void t04_2_shouldReportRejectedCase() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        assertEquals(200, uploadChecker(REJECT_CASE_2).statusCode());
        CheckResultView result = TeacherTestSupport.body(check(), CheckResultView.class);
        assertFalse(result.passed());
        assertEquals(1, result.failed());
        assertEquals(2, result.details().stream().filter(detail -> !detail.passed())
                .findFirst().orElseThrow().caseNo());
        assertTrue(result.details().stream().anyMatch(detail ->
                detail.reason() != null && detail.reason().contains("第 2 组")));
    }

    @Test
    void t04_3_shouldReportCompileFailure() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        ProblemDao dao = new ProblemDao(provider);
        ProblemVersion current = dao.findVersionById(version.id()).orElseThrow();
        dao.updateVersion(current.withScript(ScriptRole.CHECKER,
                new ScriptInfo("Checker.java", 10, "x"),
                "public class Checker { public static void main(String[] a) { int x = ; } }"));

        CheckResultView result = TeacherTestSupport.body(check(), CheckResultView.class);
        assertFalse(result.passed());
        assertTrue(result.message().contains("编译失败"));
    }

    @Test
    void t04_4_shouldReportCheckerTimeout() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        assertEquals(200, uploadChecker(SLOW).statusCode());
        CheckResultView result = TeacherTestSupport.body(check(), CheckResultView.class);
        assertFalse(result.passed());
        assertTrue(result.details().stream()
                .anyMatch(detail -> detail.reason().contains("超时")));
    }

    @Test
    void t04_5_uncheckedVersionCannotBeFrozen() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        assertEquals(200, uploadChecker(ACCEPT_ALL).statusCode());
        HttpResponse<String> response = HttpTestSupport.post(server.port(),
                "/api/teacher/versions/" + version.id() + "/freeze", teacher.token(), null);
        assertEquals(409, response.statusCode());
        assertEquals("PRECHECK_FAILED", TeacherTestSupport.errorCode(response));
    }
}
