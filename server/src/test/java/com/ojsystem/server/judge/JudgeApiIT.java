package com.ojsystem.server.judge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.LoginResponse;
import com.ojsystem.common.api.SubmitRequest;
import com.ojsystem.common.api.SubmitResponse;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.User;
import com.ojsystem.common.json.Json;
import com.ojsystem.server.ApiServer;
import com.ojsystem.server.ServerContext;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.TestDatabase;
import com.ojsystem.server.testing.AuthTestSupport;
import com.ojsystem.server.testing.HttpTestSupport;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JudgeApiIT {

    private static final String VALID_CODE =
            "public class Main { public static void main(String[] a) { System.out.println(3); } }";

    private ConnectionProvider provider;
    private ApiServer server;
    private String token;
    private Problem problem;

    @BeforeAll
    static void prepare() {
        TestDatabase.prepare();
    }

    @BeforeEach
    void setUp() throws Exception {
        TestDatabase.clearData();
        provider = TestDatabase.provider();
        User student = AuthTestSupport.createUser(provider, "2026001", Role.STUDENT,
                "计科2401", true);
        problem = JudgeTestSupport.problem(provider, student.id(), "A+B");
        JudgeTestSupport.version(provider, problem.id(), student.id(), 1000, 256,
                "builtin:exact", List.<String[]>of(new String[]{"1 2", "3"}));

        ServerContext context = AuthTestSupport.context(provider);
        server = ApiServer.start(0, context);
        LoginResponse login = HttpTestSupport.loginOk(server.port(), "2026001",
                AuthTestSupport.PASSWORD);
        token = login.token();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    void submitAndQueryWithoutLeakingHiddenData() throws Exception {
        HttpResponse<String> submit = HttpTestSupport.post(server.port(), "/api/submissions",
                token, new SubmitRequest(problem.id(), VALID_CODE));
        assertEquals(200, submit.statusCode(), submit.body());
        SubmitResponse response = Json.read(submit.body(), SubmitResponse.class);
        assertEquals("QUEUED", response.status());

        HttpResponse<String> query = HttpTestSupport.get(server.port(),
                "/api/submissions/" + response.submissionId(), token);
        assertEquals(200, query.statusCode(), query.body());
        assertTrue(query.body().contains("\"QUEUED\""));
        assertFalse(query.body().contains("public class Main"));
        assertFalse(query.body().contains("expected"));
    }

    @Test
    void duplicateSubmissionReturnsConflict() throws Exception {
        HttpResponse<String> first = HttpTestSupport.post(server.port(), "/api/submissions",
                token, new SubmitRequest(problem.id(), VALID_CODE));
        assertEquals(200, first.statusCode(), first.body());

        HttpResponse<String> second = HttpTestSupport.post(server.port(), "/api/submissions",
                token, new SubmitRequest(problem.id(), VALID_CODE));
        assertEquals(409, second.statusCode(), second.body());
        assertTrue(second.body().contains("SUBMIT_DUPLICATE"));
    }

    @Test
    void invalidSubmissionsReturnBadRequest() throws Exception {
        HttpResponse<String> empty = HttpTestSupport.post(server.port(), "/api/submissions",
                token, new SubmitRequest(problem.id(), "   "));
        assertEquals(400, empty.statusCode());
        assertTrue(empty.body().contains("SUBMIT_EMPTY_CODE"));

        HttpResponse<String> packaged = HttpTestSupport.post(server.port(), "/api/submissions",
                token, new SubmitRequest(problem.id(), "package demo; public class Main {}"));
        assertEquals(400, packaged.statusCode());
        assertTrue(packaged.body().contains("SUBMIT_INVALID_SOURCE"));
    }

    @Test
    void requiresAuthenticationAndReturns404ForUnknownSubmission() throws Exception {
        HttpResponse<String> unauthorized = HttpTestSupport.post(server.port(),
                "/api/submissions", null, new SubmitRequest(problem.id(), VALID_CODE));
        assertEquals(401, unauthorized.statusCode());

        HttpResponse<String> missing = HttpTestSupport.get(server.port(),
                "/api/submissions/999999", token);
        assertEquals(404, missing.statusCode());
        assertTrue(missing.body().contains("SUBMISSION_NOT_FOUND"));
    }
}
