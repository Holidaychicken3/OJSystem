package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.CreateVersionRequest;
import com.ojsystem.common.api.LimitsRequest;
import com.ojsystem.common.api.ProblemView;
import com.ojsystem.common.api.PublishRequest;
import com.ojsystem.common.api.SubmitRequest;
import com.ojsystem.common.api.VersionView;
import com.ojsystem.common.model.Role;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.Jdbc;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.teacher.TeacherTestSupport;
import com.ojsystem.server.testing.HttpTestSupport;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** FR-T-10 责任确认与发布。 */
class FR_T_10_PublishIT {

    private static final String GENERATOR = """
            public class Generator {
              public static void main(String[] args) { System.out.println("1 2"); }
            }
            """;
    private static final String REFERENCE = """
            public class Reference {
              public static void main(String[] args) { System.out.println("3"); }
            }
            """;
    private static final String CHECKER = """
            public class Checker {
              public static void main(String[] args) { System.exit(0); }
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
        teacher = TeacherTestSupport.createAndLogin(provider, server.port(), "T10001", Role.TEACHER);
        problem = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems", teacher.token(),
                TeacherTestSupport.problem("发布测试")), ProblemView.class);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    private VersionView preparedVersion() throws Exception {
        VersionView version = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems/" + problem.id() + "/versions", teacher.token(),
                new CreateVersionRequest("GENERATED")), VersionView.class);
        HttpTestSupport.put(server.port(), "/api/teacher/versions/" + version.id() + "/limits",
                teacher.token(), new LimitsRequest(1000, 256, 1, 42L));
        HttpTestSupport.put(server.port(), "/api/teacher/versions/" + version.id()
                + "/scripts/generator", teacher.token(),
                TeacherTestSupport.script("Generator.java", GENERATOR));
        HttpTestSupport.put(server.port(), "/api/teacher/versions/" + version.id()
                + "/scripts/reference", teacher.token(),
                TeacherTestSupport.script("Reference.java", REFERENCE));
        HttpTestSupport.put(server.port(), "/api/teacher/versions/" + version.id()
                + "/scripts/checker", teacher.token(),
                TeacherTestSupport.script("Checker.java", CHECKER));
        assertEquals(200, HttpTestSupport.post(server.port(), "/api/teacher/versions/"
                + version.id() + "/generate", teacher.token(), null).statusCode());
        assertEquals(200, HttpTestSupport.post(server.port(), "/api/teacher/versions/"
                + version.id() + "/health-check", teacher.token(), null).statusCode());
        assertEquals(200, HttpTestSupport.post(server.port(), "/api/teacher/versions/"
                + version.id() + "/checker-check", teacher.token(), null).statusCode());
        assertEquals(200, HttpTestSupport.post(server.port(), "/api/teacher/versions/"
                + version.id() + "/freeze", teacher.token(), null).statusCode());
        return version;
    }

    private HttpResponse<String> publish(VersionView version, boolean confirmed) throws Exception {
        return HttpTestSupport.post(server.port(),
                "/api/teacher/versions/" + version.id() + "/publish", teacher.token(),
                new PublishRequest(confirmed));
    }

    @Test
    void t10_1_shouldPublishAndWriteApproval() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        VersionView version = preparedVersion();
        HttpResponse<String> response = publish(version, true);
        assertEquals(200, response.statusCode(), response.body());
        VersionView published = TeacherTestSupport.body(response, VersionView.class);
        assertEquals("PUBLISHED", published.status());
        assertEquals(teacher.id(), published.confirmedBy());

        ProblemView reloaded = TeacherTestSupport.body(HttpTestSupport.get(server.port(),
                "/api/teacher/problems/" + problem.id(), teacher.token()), ProblemView.class);
        assertEquals("PUBLISHED", reloaded.status());
        assertEquals(version.id(), reloaded.currentVersionId());

        long approvals = Jdbc.withConnection(provider, connection -> {
            try (var statement = connection.prepareStatement(
                    "SELECT COUNT(*) FROM approval WHERE action = 'PROBLEM_PUBLISH'"
                            + " AND object_id = ? AND operator_id = ?")) {
                statement.setLong(1, problem.id());
                statement.setLong(2, teacher.id());
                try (var resultSet = statement.executeQuery()) {
                    resultSet.next();
                    return resultSet.getLong(1);
                }
            }
        });
        assertEquals(1, approvals);
    }

    @Test
    void t10_2_shouldRequireConfirmation() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        VersionView version = preparedVersion();
        HttpResponse<String> response = publish(version, false);
        assertEquals(400, response.statusCode());
        assertEquals("CONFIRM_REQUIRED", TeacherTestSupport.errorCode(response));
    }

    @Test
    void t10_3_shouldBlockPublishWithoutChecks() throws Exception {
        VersionView version = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems/" + problem.id() + "/versions", teacher.token(),
                new CreateVersionRequest("IMPORTED")), VersionView.class);
        HttpResponse<String> response = publish(version, true);
        assertEquals(409, response.statusCode());
        assertEquals("PRECHECK_FAILED", TeacherTestSupport.errorCode(response));
    }

    @Test
    void t10_4_studentShouldSubmitImmediatelyAfterPublish() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        VersionView version = preparedVersion();
        assertEquals(200, publish(version, true).statusCode());

        TeacherTestSupport.Account student = TeacherTestSupport.createAndLogin(provider,
                server.port(), "S10001", Role.STUDENT);
        HttpResponse<String> submit = HttpTestSupport.post(server.port(), "/api/submissions",
                student.token(), new SubmitRequest(problem.id(),
                        "public class Main { public static void main(String[] a) {} }"));
        assertTrue(submit.statusCode() == 200 || submit.statusCode() == 202, submit.body());
    }

    @Test
    void t10_5_publishedVersionShouldBeReadOnly() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        VersionView version = preparedVersion();
        assertEquals(200, publish(version, true).statusCode());

        HttpResponse<String> limits = HttpTestSupport.put(server.port(),
                "/api/teacher/versions/" + version.id() + "/limits", teacher.token(),
                new LimitsRequest(2000, 256, 1, 42L));
        assertEquals(409, limits.statusCode());

        HttpResponse<String> script = HttpTestSupport.put(server.port(),
                "/api/teacher/versions/" + version.id() + "/scripts/checker", teacher.token(),
                TeacherTestSupport.script("Checker.java", CHECKER));
        assertEquals(409, script.statusCode());
    }

    @Test
    void t10_6_operatorShouldBePublishingTeacher() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        VersionView version = preparedVersion();
        assertEquals(200, publish(version, true).statusCode());
        String operator = Jdbc.withConnection(provider, connection -> {
            try (var statement = connection.prepareStatement(
                    "SELECT operator_id FROM approval WHERE action = 'PROBLEM_PUBLISH'"
                            + " AND object_id = ?")) {
                statement.setLong(1, problem.id());
                try (var resultSet = statement.executeQuery()) {
                    resultSet.next();
                    return String.valueOf(resultSet.getLong(1));
                }
            }
        });
        assertEquals(String.valueOf(teacher.id()), operator);
    }
}
