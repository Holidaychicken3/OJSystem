package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.ojsystem.common.api.CreateVersionRequest;
import com.ojsystem.common.api.FreezeResultView;
import com.ojsystem.common.api.ImportCasesRequest;
import com.ojsystem.common.api.ImportedCaseView;
import com.ojsystem.common.api.LimitsRequest;
import com.ojsystem.common.api.ProblemView;
import com.ojsystem.common.api.PublishRequest;
import com.ojsystem.common.api.SubmissionResultResponse;
import com.ojsystem.common.api.SubmitRequest;
import com.ojsystem.common.api.SubmitResponse;
import com.ojsystem.common.api.VersionView;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.Submission;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.dao.ProblemDao;
import com.ojsystem.server.dao.SubmissionDao;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.Jdbc;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.judge.JudgeConfig;
import com.ojsystem.server.judge.JudgeEngine;
import com.ojsystem.server.judge.sandbox.SandboxFactory;
import com.ojsystem.server.teacher.TeacherTestSupport;
import com.ojsystem.server.testing.HttpTestSupport;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** FR-T-09 数据固化、哈希稳定性与篡改检测。 */
class FR_T_09_FreezeIT {

    private static final String ACCEPT_ALL = """
            public class Checker {
              public static void main(String[] args) { System.exit(0); }
            }
            """;
    private static final String SUM_MAIN = """
            public class Main {
              public static void main(String[] args) {
                java.util.Scanner scanner = new java.util.Scanner(System.in);
                System.out.println(scanner.nextLong() + scanner.nextLong());
              }
            }
            """;

    private ConnectionProvider provider;
    private ApiServer server;
    private TeacherTestSupport.Account teacher;
    private ProblemView problem;

    @BeforeAll
    static void prepareDatabase() {
        TestDatabase.prepare();
    }

    @BeforeEach
    void setUp() throws Exception {
        TestDatabase.clearData();
        provider = TestDatabase.provider();
        server = TeacherTestSupport.start(provider);
        teacher = TeacherTestSupport.createAndLogin(provider, server.port(), "T9001", Role.TEACHER);
        problem = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems", teacher.token(),
                TeacherTestSupport.problem("固化测试")), ProblemView.class);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    private VersionView importedVersion() throws Exception {
        return TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems/" + problem.id() + "/versions", teacher.token(),
                new CreateVersionRequest("IMPORTED")), VersionView.class);
    }

    private void importTwoCases(VersionView version) throws Exception {
        HttpResponse<String> response = HttpTestSupport.post(server.port(),
                "/api/teacher/versions/" + version.id() + "/cases/import", teacher.token(),
                new ImportCasesRequest(List.of(
                        TeacherTestSupport.caseFile("case1.in", "1 2"),
                        TeacherTestSupport.caseFile("case1.out", "3"),
                        TeacherTestSupport.caseFile("case2.in", "4 5"),
                        TeacherTestSupport.caseFile("case2.out", "9"))));
        assertEquals(200, response.statusCode(), response.body());
    }

    private void uploadChecker(VersionView version) throws Exception {
        assertEquals(200, HttpTestSupport.put(server.port(),
                "/api/teacher/versions/" + version.id() + "/scripts/checker", teacher.token(),
                TeacherTestSupport.script("Checker.java", ACCEPT_ALL)).statusCode());
    }

    private void check(VersionView version) throws Exception {
        assertEquals(200, HttpTestSupport.post(server.port(),
                "/api/teacher/versions/" + version.id() + "/checker-check",
                teacher.token(), null).statusCode());
    }

    private FreezeResultView freeze(VersionView version) throws Exception {
        HttpResponse<String> response = HttpTestSupport.post(server.port(),
                "/api/teacher/versions/" + version.id() + "/freeze", teacher.token(), null);
        assertEquals(200, response.statusCode(), response.body());
        return TeacherTestSupport.body(response, FreezeResultView.class);
    }

    private VersionView importedPrepared() throws Exception {
        VersionView version = importedVersion();
        importTwoCases(version);
        uploadChecker(version);
        check(version);
        return version;
    }

    private SubmissionResultResponse judgeDirectly(long submissionId, String token)
            throws Exception {
        JudgeConfig config = JudgeConfig.fromEnvironment();
        SubmissionDao submissionDao = new SubmissionDao(provider);
        Submission submission = submissionDao.claimNextQueued(java.time.Instant.now())
                .orElseThrow(() -> new IllegalStateException("没有待判提交"));
        new JudgeEngine(submissionDao, new ProblemDao(provider),
                SandboxFactory.create(config), config).judge(submission);
        return Json.read(HttpTestSupport.get(server.port(), "/api/submissions/" + submissionId,
                token).body(), SubmissionResultResponse.class);
    }

    private record Student(long id, String token) {
    }

    private Student student(String account) throws Exception {
        TeacherTestSupport.Account account1 = TeacherTestSupport.createAndLogin(provider,
                server.port(), account, Role.STUDENT);
        return new Student(account1.id(), account1.token());
    }

    private void publish(VersionView version) throws Exception {
        HttpResponse<String> publish = HttpTestSupport.post(server.port(),
                "/api/teacher/versions/" + version.id() + "/publish", teacher.token(),
                new PublishRequest(true));
        assertEquals(200, publish.statusCode(), publish.body());
    }

    private long submit(Student student) throws Exception {
        HttpResponse<String> submit = HttpTestSupport.post(server.port(), "/api/submissions",
                student.token(), new SubmitRequest(problem.id(), SUM_MAIN));
        assertTrue(submit.statusCode() == 200 || submit.statusCode() == 202, submit.body());
        return TeacherTestSupport.body(submit, SubmitResponse.class).submissionId();
    }

    @Test
    void t09_1_shouldFreezeGeneratedExpectedOutputs() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        VersionView version = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems/" + problem.id() + "/versions", teacher.token(),
                new CreateVersionRequest("GENERATED")), VersionView.class);
        HttpTestSupport.put(server.port(), "/api/teacher/versions/" + version.id() + "/limits",
                teacher.token(), new LimitsRequest(1000, 256, 1, 42L));
        HttpTestSupport.put(server.port(), "/api/teacher/versions/" + version.id()
                + "/scripts/generator", teacher.token(), TeacherTestSupport.script(
                "Generator.java", "public class Generator { public static void main(String[] a) "
                        + "{ System.out.println(\"2 3\"); } }"));
        HttpTestSupport.put(server.port(), "/api/teacher/versions/" + version.id()
                + "/scripts/reference", teacher.token(), TeacherTestSupport.script(
                "Reference.java", "public class Reference { public static void main(String[] a) "
                        + "{ System.out.println(\"5\"); } }"));
        uploadChecker(version);
        assertEquals(200, HttpTestSupport.post(server.port(),
                "/api/teacher/versions/" + version.id() + "/generate", teacher.token(), null)
                .statusCode());
        assertEquals(200, HttpTestSupport.post(server.port(),
                "/api/teacher/versions/" + version.id() + "/health-check", teacher.token(), null)
                .statusCode());
        check(version);

        FreezeResultView frozen = freeze(version);
        assertEquals(1, frozen.caseCount());
        assertTrue(frozen.dataHash().matches("[0-9a-f]{64}"));

        HttpResponse<String> cases = HttpTestSupport.get(server.port(),
                "/api/teacher/versions/" + version.id() + "/cases", teacher.token());
        ImportedCaseView[] views = Json.read(cases.body(), ImportedCaseView[].class);
        assertEquals(1, views.length);
        assertTrue(views[0].expectedBytes() > 0);
    }

    @Test
    void t09_2_importFreezeShouldNotCallScripts() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        VersionView version = importedPrepared();
        freeze(version);
        VersionView reloaded = TeacherTestSupport.body(HttpTestSupport.get(server.port(),
                "/api/teacher/versions/" + version.id(), teacher.token()), VersionView.class);
        assertEquals("CHECKED", reloaded.status());
        assertTrue(reloaded.scripts().stream()
                .noneMatch(script -> "GENERATOR".equals(script.role())
                        || "REFERENCE".equals(script.role())));
    }

    @Test
    void t09_3_judgeUsesFrozenData() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        VersionView version = importedPrepared();
        freeze(version);
        publish(version);
        Student student = student("S9002");
        long submissionId = submit(student);
        SubmissionResultResponse result = judgeDirectly(submissionId, student.token());
        assertEquals("ACCEPTED", result.status(), result.compileMessage());
        assertEquals(2, result.totalCases());
        assertEquals(2, result.passedCases());
    }

    @Test
    void t09_4_tamperingShouldBeDetected() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        VersionView version = importedPrepared();
        freeze(version);
        publish(version);
        Jdbc.withConnection(provider, connection -> Jdbc.update(connection,
                "UPDATE test_case SET expected_output = '999' WHERE version_id = ? AND case_no = 1",
                statement -> statement.setLong(1, version.id())));

        Student student = student("S9003");
        long submissionId = submit(student);
        SubmissionResultResponse result = judgeDirectly(submissionId, student.token());
        assertEquals("SYSTEM_ERROR", result.status());
        assertEquals("DATA_HASH_MISMATCH", result.errorCode());
    }

    @Test
    void t09_5_freezeShouldBeIdempotent() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        VersionView version = importedPrepared();
        FreezeResultView first = freeze(version);
        FreezeResultView second = freeze(version);
        assertEquals(first.dataHash(), second.dataHash());
        assertNotEquals(0, first.caseCount());
        assertEquals(2, TeacherTestSupport.body(HttpTestSupport.get(server.port(),
                "/api/teacher/versions/" + version.id() + "/cases", teacher.token()),
                ImportedCaseView[].class).length);
        assertFalse(first.dataHash().isBlank());
    }
}
