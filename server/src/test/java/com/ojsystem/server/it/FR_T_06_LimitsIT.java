package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.ojsystem.common.api.CreateVersionRequest;
import com.ojsystem.common.api.LimitsRequest;
import com.ojsystem.common.api.ProblemView;
import com.ojsystem.common.api.VersionView;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.VersionStatus;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.dao.ProblemDao;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.teacher.TeacherTestSupport;
import com.ojsystem.server.testing.HttpTestSupport;
import java.net.http.HttpResponse;
import java.time.Instant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** FR-T-06 限制配置：范围、模式字段互斥与发布后只读。 */
class FR_T_06_LimitsIT {

    private ConnectionProvider provider;
    private ApiServer server;
    private TeacherTestSupport.Account teacher;

    @BeforeAll
    static void prepareDatabase() {
        TestDatabase.prepare();
    }

    @BeforeEach
    void setUp() throws Exception {
        TestDatabase.clearData();
        provider = TestDatabase.provider();
        server = TeacherTestSupport.start(provider);
        teacher = TeacherTestSupport.createAndLogin(provider, server.port(), "T6001", Role.TEACHER);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    private VersionView newVersion(String title, String source) throws Exception {
        ProblemView problem = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems", teacher.token(),
                TeacherTestSupport.problem(title)), ProblemView.class);
        return TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems/" + problem.id() + "/versions", teacher.token(),
                new CreateVersionRequest(source)), VersionView.class);
    }

    private HttpResponse<String> limits(VersionView version, LimitsRequest request)
            throws Exception {
        return HttpTestSupport.put(server.port(),
                "/api/teacher/versions/" + version.id() + "/limits", teacher.token(), request);
    }

    @Test
    void t06_1_shouldPersistLimits() throws Exception {
        VersionView imported = newVersion("导入限制", "IMPORTED");
        HttpResponse<String> response = limits(imported, new LimitsRequest(1200, 512, null, null));
        assertEquals(200, response.statusCode(), response.body());
        VersionView updated = TeacherTestSupport.body(response, VersionView.class);
        assertEquals(1200, updated.timeLimitMs());
        assertEquals(512, updated.memoryLimitMb());

        VersionView generated = newVersion("生成限制", "GENERATED");
        HttpResponse<String> generatedResponse = limits(generated,
                new LimitsRequest(1000, 256, 10, 42L));
        assertEquals(200, generatedResponse.statusCode(), generatedResponse.body());
        VersionView generatedView = TeacherTestSupport.body(generatedResponse, VersionView.class);
        assertEquals(10, generatedView.caseCount());
        assertEquals(42L, generatedView.randomSeed());
    }

    @Test
    void t06_2_shouldRejectOutOfRangeLimits() throws Exception {
        VersionView version = newVersion("越界", "IMPORTED");
        assertEquals(400, limits(version, new LimitsRequest(0, 256, null, null)).statusCode());
        assertEquals(400, limits(version, new LimitsRequest(10001, 256, null, null)).statusCode());
        assertEquals(400, limits(version, new LimitsRequest(1000, 15, null, null)).statusCode());
        assertEquals(400, limits(version, new LimitsRequest(1000, 1025, null, null)).statusCode());
        assertEquals("LIMIT_INVALID", TeacherTestSupport.errorCode(
                limits(version, new LimitsRequest(0, 256, null, null))));
    }

    @Test
    void t06_4_shouldEnforceCaseCountForGenerated() throws Exception {
        VersionView version = newVersion("用例数", "GENERATED");
        assertEquals(400, limits(version, new LimitsRequest(1000, 256, 0, 42L)).statusCode());
        assertEquals(400, limits(version, new LimitsRequest(1000, 256, 51, 42L)).statusCode());
        assertEquals(400, limits(version, new LimitsRequest(1000, 256, 10, null)).statusCode());
        assertEquals(400, limits(version, new LimitsRequest(1000, 256, null, 42L)).statusCode());
    }

    @Test
    void importModeShouldRejectCaseCountAndSeed() throws Exception {
        VersionView version = newVersion("字段互斥", "IMPORTED");
        assertEquals(400, limits(version, new LimitsRequest(1000, 256, 3, 42L)).statusCode());
        assertEquals(400, limits(version, new LimitsRequest(1000, 256, 3, null)).statusCode());
    }

    @Test
    void t06_5_publishedVersionLimitsAreReadOnly() throws Exception {
        VersionView version = newVersion("发布后只读", "IMPORTED");
        ProblemDao dao = new ProblemDao(provider);
        ProblemVersion draft = dao.findVersionById(version.id()).orElseThrow();
        dao.updateVersion(draft.withStatus(VersionStatus.CHECKED));
        dao.publishDraftVersion(version.id(), draft.problemId(), teacher.id(), Instant.now(), null);

        HttpResponse<String> response = limits(version, new LimitsRequest(2000, 256, null, null));
        assertEquals(409, response.statusCode());
        assertEquals("PROBLEM_PUBLISHED_READONLY", TeacherTestSupport.errorCode(response));
    }
}
