package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.CheckResultView;
import com.ojsystem.common.api.CreateVersionRequest;
import com.ojsystem.common.api.ImportedCaseView;
import com.ojsystem.common.api.LimitsRequest;
import com.ojsystem.common.api.ProblemView;
import com.ojsystem.common.api.VersionView;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.model.Role;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.teacher.TeacherTestSupport;
import com.ojsystem.server.testing.HttpTestSupport;
import java.net.http.HttpResponse;
import java.util.Arrays;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** FR-T-08 参考解资源体检。 */
class FR_T_08_HealthCheckIT {

    private static final String GENERATOR = """
            public class Generator {
              public static void main(String[] args) {
                int caseNo = Integer.parseInt(args[1]);
                System.out.println(caseNo + " " + (caseNo + 1));
              }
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
        teacher = TeacherTestSupport.createAndLogin(provider, server.port(), "T8001", Role.TEACHER);
        problem = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems", teacher.token(),
                TeacherTestSupport.problem("体检测试")), ProblemView.class);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    private VersionView newVersion(int memoryLimitMb, int caseCount) throws Exception {
        VersionView version = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems/" + problem.id() + "/versions", teacher.token(),
                new CreateVersionRequest("GENERATED")), VersionView.class);
        HttpResponse<String> limits = HttpTestSupport.put(server.port(),
                "/api/teacher/versions/" + version.id() + "/limits", teacher.token(),
                new LimitsRequest(1000, memoryLimitMb, caseCount, 42L));
        assertEquals(200, limits.statusCode(), limits.body());
        return version;
    }

    private void upload(VersionView version, String role, String file, String source)
            throws Exception {
        HttpResponse<String> response = HttpTestSupport.put(server.port(),
                "/api/teacher/versions/" + version.id() + "/scripts/" + role, teacher.token(),
                TeacherTestSupport.script(file, source));
        assertEquals(200, response.statusCode(), response.body());
    }

    private void generate(VersionView version) throws Exception {
        HttpResponse<String> response = HttpTestSupport.post(server.port(),
                "/api/teacher/versions/" + version.id() + "/generate", teacher.token(), null);
        assertEquals(200, response.statusCode(), response.body());
    }

    private CheckResultView health(VersionView version) throws Exception {
        HttpResponse<String> response = HttpTestSupport.post(server.port(),
                "/api/teacher/versions/" + version.id() + "/health-check", teacher.token(), null);
        assertEquals(200, response.statusCode(), response.body());
        return TeacherTestSupport.body(response, CheckResultView.class);
    }

    private void prepare(VersionView version, String reference) throws Exception {
        upload(version, "generator", "Generator.java", GENERATOR);
        upload(version, "checker", "Checker.java", CHECKER);
        upload(version, "reference", "Reference.java", reference);
        generate(version);
    }

    @Test
    void t08_1_shouldPassAndPersistExpectedOutputs() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        VersionView version = newVersion(256, 2);
        prepare(version, """
                public class Reference {
                  public static void main(String[] args) {
                    java.util.Scanner scanner = new java.util.Scanner(System.in);
                    long a = scanner.nextLong();
                    long b = scanner.nextLong();
                    System.out.println(a + b);
                  }
                }
                """);
        CheckResultView result = health(version);
        assertTrue(result.passed(), result.message());
        assertEquals(2, result.total());
        assertTrue(result.details().stream().allMatch(detail -> detail.elapsedMs() >= 0));

        HttpResponse<String> cases = HttpTestSupport.get(server.port(),
                "/api/teacher/versions/" + version.id() + "/cases", teacher.token());
        ImportedCaseView[] views = Json.read(cases.body(), ImportedCaseView[].class);
        assertEquals(2, views.length);
        assertTrue(Arrays.stream(views).allMatch(view -> view.expectedBytes() > 0));
    }

    @Test
    void t08_2_shouldReportTimeoutWithMeasuredAndLimit() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        VersionView version = newVersion(256, 2);
        prepare(version, """
                public class Reference {
                  public static void main(String[] args) throws Exception {
                    java.util.Scanner scanner = new java.util.Scanner(System.in);
                    long a = scanner.nextLong();
                    long b = scanner.nextLong();
                    if (b == 2) { Thread.sleep(8_000); }
                    System.out.println(a + b);
                  }
                }
                """);
        CheckResultView result = health(version);
        assertFalse(result.passed());
        assertTrue(result.details().stream().anyMatch(detail ->
                detail.reason().contains("超时") && detail.reason().contains("限制 1000 ms")));
    }

    @Test
    void t08_3_shouldReportMemoryLimit() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        VersionView version = newVersion(16, 2);
        prepare(version, """
                public class Reference {
                  public static void main(String[] args) {
                    java.util.Scanner scanner = new java.util.Scanner(System.in);
                    long a = scanner.nextLong();
                    long b = scanner.nextLong();
                    if (b == 2) { byte[] memory = new byte[200 * 1024 * 1024]; }
                    System.out.println(a + b);
                  }
                }
                """);
        CheckResultView result = health(version);
        assertFalse(result.passed());
        assertTrue(result.details().stream().anyMatch(detail ->
                detail.reason().contains("内存超限") && detail.reason().contains("限制 16 MB")));
    }

    @Test
    void t08_4_shouldReportRuntimeFailure() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        VersionView version = newVersion(256, 2);
        prepare(version, """
                public class Reference {
                  public static void main(String[] args) {
                    java.util.Scanner scanner = new java.util.Scanner(System.in);
                    long a = scanner.nextLong();
                    long b = scanner.nextLong();
                    if (b == 2) { System.exit(3); }
                    System.out.println(a + b);
                  }
                }
                """);
        CheckResultView result = health(version);
        assertFalse(result.passed());
        assertTrue(result.details().stream().anyMatch(detail ->
                detail.reason().contains("运行失败")));
    }

    @Test
    void t08_5_importModeShouldRejectHealthCheck() throws Exception {
        VersionView imported = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems/" + problem.id() + "/versions", teacher.token(),
                new CreateVersionRequest("IMPORTED")), VersionView.class);
        HttpResponse<String> response = HttpTestSupport.post(server.port(),
                "/api/teacher/versions/" + imported.id() + "/health-check", teacher.token(), null);
        assertEquals(409, response.statusCode());
        assertTrue(response.body().contains("导入模式不执行资源体检"));
    }

    @Test
    void t08_6_referenceShouldBeSandboxed() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        VersionView version = newVersion(256, 2);
        prepare(version, """
                public class Reference {
                  public static void main(String[] args) throws Exception {
                    java.nio.file.Files.writeString(
                        java.nio.file.Path.of("/work/evil.txt"), "x");
                    System.out.println("done");
                  }
                }
                """);
        CheckResultView result = health(version);
        assertFalse(result.passed());
    }
}
