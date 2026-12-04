package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.CreateVersionRequest;
import com.ojsystem.common.api.GenerateResultView;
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

/** FR-T-07 数据生成：可复现、种子变化、异常与超时定位、输出上限。 */
class FR_T_07_GenerationIT {

    private static final String DETERMINISTIC = """
            public class Generator {
              public static void main(String[] args) {
                long seed = Long.parseLong(args[0]);
                int caseNo = Integer.parseInt(args[1]);
                System.out.println((seed * 100 + caseNo) + " " + caseNo);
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
        teacher = TeacherTestSupport.createAndLogin(provider, server.port(), "T7001", Role.TEACHER);
        ProblemView problem = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems", teacher.token(),
                TeacherTestSupport.problem("生成测试")), ProblemView.class);
        version = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems/" + problem.id() + "/versions", teacher.token(),
                new CreateVersionRequest("GENERATED")), VersionView.class);
        HttpTestSupport.put(server.port(), "/api/teacher/versions/" + version.id() + "/limits",
                teacher.token(), new LimitsRequest(1000, 256, 3, 42L));
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    private void uploadGenerator(String source) throws Exception {
        HttpResponse<String> response = HttpTestSupport.put(server.port(),
                "/api/teacher/versions/" + version.id() + "/scripts/generator", teacher.token(),
                TeacherTestSupport.script("Generator.java", source));
        assertEquals(200, response.statusCode(), response.body());
    }

    private HttpResponse<String> generate() throws Exception {
        return HttpTestSupport.post(server.port(),
                "/api/teacher/versions/" + version.id() + "/generate", teacher.token(), null);
    }

    @Test
    void t07_1_shouldGenerateTenInputs() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        HttpTestSupport.put(server.port(), "/api/teacher/versions/" + version.id() + "/limits",
                teacher.token(), new LimitsRequest(1000, 256, 3, 42L));
        uploadGenerator(DETERMINISTIC);
        HttpResponse<String> response = generate();
        assertEquals(200, response.statusCode(), response.body());
        GenerateResultView result = TeacherTestSupport.body(response, GenerateResultView.class);
        assertEquals(3, result.caseCount());
        assertEquals(3, result.cases().size());
        assertEquals(1, result.cases().get(0).caseNo());
        assertTrue(result.aggregateHash().matches("[0-9a-f]{64}"));
    }

    @Test
    void t07_2_sameSeedShouldBeReproducible() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        uploadGenerator(DETERMINISTIC);
        GenerateResultView first = TeacherTestSupport.body(generate(), GenerateResultView.class);
        GenerateResultView second = TeacherTestSupport.body(generate(), GenerateResultView.class);
        assertEquals(first.aggregateHash(), second.aggregateHash());
        for (int i = 0; i < first.cases().size(); i++) {
            assertEquals(first.cases().get(i).inputHash(), second.cases().get(i).inputHash());
        }
    }

    @Test
    void t07_3_differentSeedShouldChangeData() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        uploadGenerator(DETERMINISTIC);
        GenerateResultView first = TeacherTestSupport.body(generate(), GenerateResultView.class);
        HttpResponse<String> limits = HttpTestSupport.put(server.port(),
                "/api/teacher/versions/" + version.id() + "/limits", teacher.token(),
                new LimitsRequest(1000, 256, 3, 43L));
        assertEquals(200, limits.statusCode());
        GenerateResultView second = TeacherTestSupport.body(generate(), GenerateResultView.class);
        assertNotEquals(first.aggregateHash(), second.aggregateHash());
    }

    @Test
    void t07_4_generatorFailureShouldLocateCase() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        uploadGenerator("""
                public class Generator {
                  public static void main(String[] args) {
                    if (Integer.parseInt(args[1]) == 2) {
                      System.err.println("boom");
                      System.exit(7);
                    }
                    System.out.println("ok");
                  }
                }
                """);
        HttpResponse<String> response = generate();
        assertEquals(400, response.statusCode());
        assertEquals("GENERATE_FAILED", TeacherTestSupport.errorCode(response));
        assertTrue(response.body().contains("用例 2"));
        assertTrue(response.body().contains("7"));
    }

    @Test
    void t07_5_generatorTimeoutShouldLocateCase() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        uploadGenerator("""
                public class Generator {
                  public static void main(String[] args) throws Exception {
                    if (Integer.parseInt(args[1]) == 2) {
                      Thread.sleep(16_000);
                    }
                    System.out.println("ok");
                  }
                }
                """);
        HttpResponse<String> response = generate();
        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("用例 2"));
        assertTrue(response.body().contains("TIME_LIMIT_EXCEEDED"));
    }

    @Test
    void t07_6_oversizedGeneratedDataShouldBeRejected() throws Exception {
        TeacherTestSupport.assumeSandboxReady();
        uploadGenerator("""
                public class Generator {
                  public static void main(String[] args) {
                    if (Integer.parseInt(args[1]) == 2) {
                      System.out.println("a".repeat(10 * 1024 * 1024 + 1));
                    } else {
                      System.out.println("ok");
                    }
                  }
                }
                """);
        HttpResponse<String> response = generate();
        assertEquals(400, response.statusCode());
        assertEquals("GENERATE_FAILED", TeacherTestSupport.errorCode(response));
        assertTrue(response.body().contains("10 MB"));
    }
}
