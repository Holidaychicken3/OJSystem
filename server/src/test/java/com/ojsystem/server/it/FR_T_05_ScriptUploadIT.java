package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.CheckResultView;
import com.ojsystem.common.api.CreateVersionRequest;
import com.ojsystem.common.api.LimitsRequest;
import com.ojsystem.common.api.ProblemView;
import com.ojsystem.common.api.VersionView;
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

/** FR-T-05 脚本上传：格式、大小、编译与三角色目录隔离。 */
class FR_T_05_ScriptUploadIT {

    private static final String GENERATOR = """
            public class Generator {
              public static void main(String[] args) {
                System.out.println(args[0] + " " + args[1]);
              }
            }
            """;
    private static final String REFERENCE = """
            public class Reference {
              public static void main(String[] args) throws Exception {
                java.util.Scanner scanner = new java.util.Scanner(System.in);
                long a = scanner.nextLong();
                long b = scanner.nextLong();
                System.out.println(a + b);
              }
            }
            """;
    private static final String CHECKER = """
            public class Checker {
              public static void main(String[] args) throws Exception {
                String user = java.nio.file.Files.readString(
                    java.nio.file.Path.of(args[1])).trim();
                String expected = java.nio.file.Files.readString(
                    java.nio.file.Path.of(args[2])).trim();
                System.exit(user.equals(expected) ? 0 : 1);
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
        teacher = TeacherTestSupport.createAndLogin(provider, server.port(), "T5001", Role.TEACHER);
        ProblemView problem = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems", teacher.token(),
                TeacherTestSupport.problem("脚本测试")), ProblemView.class);
        version = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems/" + problem.id() + "/versions", teacher.token(),
                new CreateVersionRequest("GENERATED")), VersionView.class);
        HttpTestSupport.put(server.port(), "/api/teacher/versions/" + version.id() + "/limits",
                teacher.token(), new LimitsRequest(1000, 256, 2, 42L));
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    private HttpResponse<String> upload(String role, String fileName, String source)
            throws Exception {
        return HttpTestSupport.put(server.port(),
                "/api/teacher/versions/" + version.id() + "/scripts/" + role, teacher.token(),
                TeacherTestSupport.script(fileName, source));
    }

    @Test
    void t05_1_shouldUploadThreeScripts() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        assertEquals(200, upload("generator", "Generator.java", GENERATOR).statusCode());
        assertEquals(200, upload("reference", "Reference.java", REFERENCE).statusCode());
        assertEquals(200, upload("checker", "Checker.java", CHECKER).statusCode());

        VersionView reloaded = TeacherTestSupport.body(HttpTestSupport.get(server.port(),
                "/api/teacher/versions/" + version.id(), teacher.token()), VersionView.class);
        assertEquals(3, reloaded.scripts().size());
        assertTrue(reloaded.scripts().stream()
                .allMatch(script -> script.sha256().matches("[0-9a-f]{64}")));
    }

    @Test
    void t05_2_missingScriptsBlockHealthCheck() throws Exception {
        HttpResponse<String> response = HttpTestSupport.post(server.port(),
                "/api/teacher/versions/" + version.id() + "/health-check", teacher.token(), null);
        assertEquals(409, response.statusCode());
        assertEquals("PRECHECK_FAILED", TeacherTestSupport.errorCode(response));
    }

    @Test
    void t05_3_shouldRejectInvalidScriptFiles() throws Exception {
        assertEquals(400, upload("generator", "Generator.txt", GENERATOR).statusCode());
        assertEquals(400, upload("generator", "Generator.java", "").statusCode());
        assertEquals(400, upload("generator", "Generator.java",
                "package demo;\npublic class Generator { public static void main(String[] a) {} }")
                .statusCode());
        assertEquals(400, upload("generator", "Generator.java",
                "public class Generator { void run() {} }").statusCode());
    }

    @Test
    void t05_4_shouldReportCompileErrors() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        HttpResponse<String> response = upload("generator", "Generator.java",
                "public class Generator { public static void main(String[] a) { int x = ; } }");
        assertEquals(400, response.statusCode());
        assertEquals("SCRIPT_VALIDATION_FAILED", TeacherTestSupport.errorCode(response));
        assertTrue(response.body().contains("编译失败"));
    }

    @Test
    void t05_5_shouldRejectOversizedScript() throws Exception {
        String source = "public class Generator { public static void main(String[] a) {/*"
                + "a".repeat(256 * 1024) + "*/} }";
        HttpResponse<String> response = upload("generator", "Generator.java", source);
        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("256 KB"));
    }

    @Test
    void t05_6_sameClassNameShouldCompileInSeparateDirectories() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        String generator = """
                public class Main {
                  public static void main(String[] args) { System.out.println("1 2"); }
                }
                """;
        String reference = """
                public class Main {
                  public static void main(String[] args) { System.out.println("3"); }
                }
                """;
        String checker = """
                public class Main {
                  public static void main(String[] args) { System.exit(0); }
                }
                """;
        assertEquals(200, upload("generator", "Main.java", generator).statusCode());
        assertEquals(200, upload("reference", "Main.java", reference).statusCode());
        assertEquals(200, upload("checker", "Main.java", checker).statusCode());
    }

    @Test
    void importModeOnlyAllowsChecker() throws Exception {
        ProblemView problem = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems", teacher.token(),
                TeacherTestSupport.problem("导入脚本")), ProblemView.class);
        VersionView imported = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems/" + problem.id() + "/versions", teacher.token(),
                new CreateVersionRequest("IMPORTED")), VersionView.class);
        TeacherTestSupport.assumeSandboxReady();
        HttpResponse<String> response = HttpTestSupport.put(server.port(),
                "/api/teacher/versions/" + imported.id() + "/scripts/checker", teacher.token(),
                TeacherTestSupport.script("Checker.java", CHECKER));
        assertEquals(200, response.statusCode(), response.body());
    }
}
