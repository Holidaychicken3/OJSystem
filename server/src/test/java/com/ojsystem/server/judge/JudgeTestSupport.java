package com.ojsystem.server.judge;

import com.ojsystem.common.model.DataSourceType;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.Submission;
import com.ojsystem.common.model.TestCase;
import com.ojsystem.common.model.User;
import com.ojsystem.server.dao.ProblemDao;
import com.ojsystem.server.dao.SubmissionDao;
import com.ojsystem.server.dao.UserDao;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.Fixtures;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/** S4 判题测试夹具：建用户、题目、版本、用例与提交。 */
public final class JudgeTestSupport {

    public static User student(ConnectionProvider provider, String account) {
        return new UserDao(provider).insert(new User(null, account, "学生-" + account, "hash",
                Role.STUDENT, "计科2401", true, null, null));
    }

    public static Problem problem(ConnectionProvider provider, long creatorId, String title) {
        return new ProblemDao(provider).insert(Fixtures.problem(creatorId, title));
    }

    public static ProblemVersion version(ConnectionProvider provider, long problemId, long creatorId,
                                         int timeLimitMs, int memoryLimitMb, String checkerSource,
                                         List<String[]> cases) {
        List<TestCase> testCases = new ArrayList<>();
        for (int index = 0; index < cases.size(); index++) {
            String[] pair = cases.get(index);
            testCases.add(new TestCase(null, 0L, index + 1, pair[0], pair[1],
                    DataSourceType.IMPORTED, "in-" + index, "out-" + index));
        }
        ProblemVersion version = new ProblemVersion(null, problemId, 1, DataSourceType.IMPORTED,
                null, null, checkerSource, timeLimitMs, memoryLimitMb, testCases.size(), null,
                "data-hash", creatorId, null, null, null);
        return new ProblemDao(provider).publishVersion(version, testCases, null);
    }

    public static Submission queuedSubmission(ConnectionProvider provider, long studentId,
                                              long problemId, long versionId, String code) {
        return new SubmissionDao(provider).insert(new Submission(null, studentId, problemId,
                versionId, code, sha256(code), "java", JudgeStatus.QUEUED, null, null));
    }

    public static Submission claim(ConnectionProvider provider) {
        return new SubmissionDao(provider).claimNextQueued(java.time.Instant.now())
                .orElseThrow(() -> new IllegalStateException("队列为空"));
    }

    public static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private JudgeTestSupport() {
    }
}
