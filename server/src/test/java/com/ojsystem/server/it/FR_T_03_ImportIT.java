package com.ojsystem.server.it;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.CaseFilePayload;
import com.ojsystem.common.api.CreateVersionRequest;
import com.ojsystem.common.api.ImportCasesRequest;
import com.ojsystem.common.api.ImportResultView;
import com.ojsystem.common.api.ImportedCaseView;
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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** FR-T-03 输入输出对导入：命名、配对、编码、大小、上限与原子性。 */
class FR_T_03_ImportIT {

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
        teacher = TeacherTestSupport.createAndLogin(provider, server.port(), "T3001", Role.TEACHER);
        ProblemView problem = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems", teacher.token(),
                TeacherTestSupport.problem("导入测试")), ProblemView.class);
        version = TeacherTestSupport.body(HttpTestSupport.post(server.port(),
                "/api/teacher/problems/" + problem.id() + "/versions", teacher.token(),
                new CreateVersionRequest("IMPORTED")), VersionView.class);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    private HttpResponse<String> importFiles(List<CaseFilePayload> files) throws Exception {
        return HttpTestSupport.post(server.port(),
                "/api/teacher/versions/" + version.id() + "/cases/import", teacher.token(),
                new ImportCasesRequest(files));
    }

    private List<ImportedCaseView> listCases() throws Exception {
        HttpResponse<String> response = HttpTestSupport.get(server.port(),
                "/api/teacher/versions/" + version.id() + "/cases", teacher.token());
        return Arrays.asList(Json.read(response.body(), ImportedCaseView[].class));
    }

    @Test
    void t03_1_shouldImportValidPairs() throws Exception {
        HttpResponse<String> response = importFiles(List.of(
                TeacherTestSupport.caseFile("case1.in", "1 2"),
                TeacherTestSupport.caseFile("case1.out", "3"),
                TeacherTestSupport.caseFile("case2.in", "4 5"),
                TeacherTestSupport.caseFile("case2.out", "9"),
                TeacherTestSupport.caseFile("case3.in", "7 8"),
                TeacherTestSupport.caseFile("case3.out", "15")));
        assertEquals(200, response.statusCode(), response.body());
        assertEquals(3, TeacherTestSupport.body(response, ImportResultView.class).imported());
        List<ImportedCaseView> cases = listCases();
        assertEquals(3, cases.size());
        assertEquals(1, cases.get(0).caseNo());
        assertEquals(3, cases.get(2).caseNo());
        assertTrue(cases.get(0).inputHash().matches("[0-9a-f]{64}"));
    }

    @Test
    void t03_2_shouldRejectMissingPairAtomically() throws Exception {
        HttpResponse<String> response = importFiles(List.of(
                TeacherTestSupport.caseFile("case1.in", "1"),
                TeacherTestSupport.caseFile("case1.out", "1"),
                TeacherTestSupport.caseFile("case3.in", "3")));
        assertEquals(400, response.statusCode());
        assertEquals("IMPORT_VALIDATION_FAILED", TeacherTestSupport.errorCode(response));
        assertTrue(response.body().contains("缺失：case3.out"));
        assertEquals(0, listCases().size());
    }

    @Test
    void t03_3_shouldRejectExtraOutput() throws Exception {
        HttpResponse<String> response = importFiles(List.of(
                TeacherTestSupport.caseFile("case1.in", "1"),
                TeacherTestSupport.caseFile("case1.out", "1"),
                TeacherTestSupport.caseFile("case4.out", "4")));
        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("多余：case4.out"));
    }

    @Test
    void t03_4_shouldRejectEmptyNonUtf8AndOversizedFiles() throws Exception {
        assertTrue(importFiles(List.of(TeacherTestSupport.caseFile("case1.in", ""),
                TeacherTestSupport.caseFile("case1.out", "1"))).body().contains("EMPTY_FILE"));

        CaseFilePayload invalidUtf8 = new CaseFilePayload("case1.in",
                Base64.getEncoder().encodeToString(new byte[]{(byte) 0xff, (byte) 0xfe}));
        assertTrue(importFiles(List.of(invalidUtf8,
                TeacherTestSupport.caseFile("case1.out", "1"))).body().contains("ENCODING_INVALID"));

        byte[] large = new byte[10 * 1024 * 1024 + 1];
        Arrays.fill(large, (byte) 'a');
        CaseFilePayload tooLarge = new CaseFilePayload("case1.in",
                Base64.getEncoder().encodeToString(large));
        assertTrue(importFiles(List.of(tooLarge,
                TeacherTestSupport.caseFile("case1.out", "1"))).body().contains("TOO_LARGE"));
    }

    @Test
    void t03_5_shouldRejectInvalidNames() throws Exception {
        HttpResponse<String> response = importFiles(List.of(
                TeacherTestSupport.caseFile("case01.in", "1"),
                TeacherTestSupport.caseFile("case01.out", "1")));
        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("NAME_INVALID"));
        assertTrue(response.body().contains("case1.in"));
    }

    @Test
    void t03_6_shouldRejectPathTraversal() throws Exception {
        HttpResponse<String> response = importFiles(List.of(
                TeacherTestSupport.caseFile("../case1.in", "1"),
                TeacherTestSupport.caseFile("case1.out", "1")));
        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("NAME_INVALID"));
    }

    @Test
    void t03_7_shouldRejectMoreThanFiftyCases() throws Exception {
        List<CaseFilePayload> files = new ArrayList<>();
        for (int i = 1; i <= 51; i++) {
            files.add(TeacherTestSupport.caseFile("case" + i + ".in", "in-" + i));
            files.add(TeacherTestSupport.caseFile("case" + i + ".out", "out-" + i));
        }
        HttpResponse<String> response = importFiles(files);
        assertEquals(400, response.statusCode());
        assertTrue(response.body().contains("TOO_MANY_CASES"));
        assertEquals(0, listCases().size());
    }
}
