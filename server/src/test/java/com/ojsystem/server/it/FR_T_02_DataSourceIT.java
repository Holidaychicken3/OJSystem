package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import com.ojsystem.common.api.CreateVersionRequest;
import com.ojsystem.common.api.LimitsRequest;
import com.ojsystem.common.api.ProblemView;
import com.ojsystem.common.api.VersionView;
import com.ojsystem.common.model.DataSourceType;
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

/** FR-T-02 数据来源选择与不可切换；FR-T-11 版本管理。 */
class FR_T_02_DataSourceIT {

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
        teacher = TeacherTestSupport.createAndLogin(provider, server.port(), "T2001", Role.TEACHER);
        HttpResponse<String> created = HttpTestSupport.post(server.port(), "/api/teacher/problems",
                teacher.token(), TeacherTestSupport.problem("来源测试"));
        problem = TeacherTestSupport.body(created, ProblemView.class);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    private VersionView createVersion(String source) throws Exception {
        HttpResponse<String> response = HttpTestSupport.post(server.port(),
                "/api/teacher/problems/" + problem.id() + "/versions", teacher.token(),
                new CreateVersionRequest(source));
        assertEquals(200, response.statusCode(), response.body());
        return TeacherTestSupport.body(response, VersionView.class);
    }

    @Test
    void t02_1_shouldPersistDataSource() throws Exception {
        VersionView imported = createVersion("IMPORTED");
        assertEquals("IMPORTED", imported.dataSource());
        assertEquals("DRAFT", imported.status());
        assertEquals(1, imported.versionNo());

        ProblemView another = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems", teacher.token(),
                TeacherTestSupport.problem("生成题")), ProblemView.class);
        HttpResponse<String> response = HttpTestSupport.post(server.port(),
                "/api/teacher/problems/" + another.id() + "/versions", teacher.token(),
                new CreateVersionRequest("GENERATED"));
        assertEquals("GENERATED",
                TeacherTestSupport.body(response, VersionView.class).dataSource());
    }

    @Test
    void t02_2_shouldRejectSecondDraftVersion() throws Exception {
        VersionView version = createVersion("IMPORTED");
        HttpResponse<String> response = HttpTestSupport.post(server.port(),
                "/api/teacher/problems/" + problem.id() + "/versions", teacher.token(),
                new CreateVersionRequest("GENERATED"));
        assertEquals(409, response.statusCode());
        assertEquals("VERSION_DRAFT_EXISTS", TeacherTestSupport.errorCode(response));

        VersionView reloaded = TeacherTestSupport.body(HttpTestSupport.get(server.port(),
                "/api/teacher/versions/" + version.id(), teacher.token()), VersionView.class);
        assertEquals("IMPORTED", reloaded.dataSource());
    }

    @Test
    void t02_3_publishedVersionShouldBeReadOnlyAndNewVersionAllowed() throws Exception {
        VersionView version = createVersion("IMPORTED");
        ProblemDao dao = new ProblemDao(provider);
        ProblemVersion draft = dao.findVersionById(version.id()).orElseThrow();
        dao.updateVersion(draft.withStatus(VersionStatus.CHECKED));
        dao.publishDraftVersion(version.id(), problem.id(), teacher.id(), Instant.now(), null);

        VersionView published = TeacherTestSupport.body(HttpTestSupport.get(server.port(),
                "/api/teacher/versions/" + version.id(), teacher.token()), VersionView.class);
        assertEquals("PUBLISHED", published.status());
        assertEquals("IMPORTED", published.dataSource());

        HttpResponse<String> modify = HttpTestSupport.put(server.port(),
                "/api/teacher/versions/" + version.id() + "/limits", teacher.token(),
                new LimitsRequest(1200, 256, null, null));
        assertEquals(409, modify.statusCode());

        VersionView next = createVersion("GENERATED");
        assertEquals(2, next.versionNo());
        assertNotEquals(version.id(), next.id());
        assertEquals(DataSourceType.GENERATED, DataSourceType.valueOf(next.dataSource()));
    }

    @Test
    void t02_4_importModeShouldRejectGeneratorScript() throws Exception {
        VersionView version = createVersion("IMPORTED");
        HttpResponse<String> response = HttpTestSupport.put(server.port(),
                "/api/teacher/versions/" + version.id() + "/scripts/generator", teacher.token(),
                TeacherTestSupport.script("Generator.java",
                        "public class Generator { public static void main(String[] a) {} }"));
        assertEquals(400, response.statusCode());
        assertEquals("SCRIPT_VALIDATION_FAILED", TeacherTestSupport.errorCode(response));
    }
}
