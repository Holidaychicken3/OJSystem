package com.ojsystem.server.db;

import com.ojsystem.common.model.Approval;
import com.ojsystem.common.model.ApprovalAction;
import com.ojsystem.common.model.CaseResult;
import com.ojsystem.common.model.CaseResultStatus;
import com.ojsystem.common.model.DataSourceType;
import com.ojsystem.common.model.JudgeRecord;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.Submission;
import com.ojsystem.common.model.TestCase;
import com.ojsystem.common.model.User;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** 测试数据构造器，避免各测试类重复拼装记录。 */
public final class Fixtures {

    public static User user(String account, Role role, String className) {
        return new User(null, account, "姓名-" + account, "hash-" + account, role, className,
                true, null, null);
    }

    public static Problem problem(long creatorId, String title) {
        return new Problem(null, title, "# 题面\n求和", "两个整数", "一个整数", "1 2 -> 3",
                "循环,数组", "EASY", null, creatorId, null, null);
    }

    public static ProblemVersion version(long problemId, long createdBy, int versionNo,
                                         int caseCount) {
        return new ProblemVersion(null, problemId, versionNo, DataSourceType.IMPORTED,
                null, null, "public class Checker {}", 1000, 256, caseCount, null,
                "hash-data", createdBy, null, null, null);
    }

    public static List<TestCase> cases(int count) {
        List<TestCase> cases = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            cases.add(new TestCase(null, 0L, i, i + " " + (i + 1), String.valueOf(i + (i + 1)),
                    DataSourceType.IMPORTED, "in-" + i, "out-" + i));
        }
        return cases;
    }

    public static Submission submission(long studentId, long problemId, long versionId,
                                        String code, String codeHash) {
        return new Submission(null, studentId, problemId, versionId, code, codeHash, "java",
                JudgeStatus.QUEUED, null, null);
    }

    public static Approval approval(long operatorId, long problemId, int versionNo) {
        return new Approval(null, ApprovalAction.PROBLEM_PUBLISH, "PROBLEM", problemId,
                versionNo, operatorId, Instant.now(), "APPROVED", "测试发布");
    }

    public static JudgeRecord judgeRecord(long submissionId, long versionId) {
        return new JudgeRecord(null, submissionId, versionId, JudgeStatus.ACCEPTED, 2, 2, 120L,
                40, 80, "NONE", Instant.now(), null);
    }

    public static List<CaseResult> caseResults(int count) {
        List<CaseResult> results = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            results.add(new CaseResult(null, 0L, i, CaseResultStatus.PASSED, 30L, 20, 50, "NONE"));
        }
        return results;
    }

    private Fixtures() {
    }
}
