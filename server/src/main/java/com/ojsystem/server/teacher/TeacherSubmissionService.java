package com.ojsystem.server.teacher;

import com.ojsystem.common.api.ErrorCode;
import com.ojsystem.common.api.TeacherSubmissionDetail;
import com.ojsystem.common.api.TeacherSubmissionPage;
import com.ojsystem.common.api.TeacherSubmissionView;
import com.ojsystem.common.model.CaseResult;
import com.ojsystem.common.model.JudgeRecord;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Submission;
import com.ojsystem.common.model.TestCase;
import com.ojsystem.server.dao.ProblemDao;
import com.ojsystem.server.dao.SubmissionDao;
import com.ojsystem.server.http.ApiException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** 教师提交记录查看（FR-T-13）。 */
public final class TeacherSubmissionService {

    public static final int PAGE_SIZE = 20;

    private final ProblemDao problemDao;
    private final SubmissionDao submissionDao;

    public TeacherSubmissionService(ProblemDao problemDao, SubmissionDao submissionDao) {
        this.problemDao = problemDao;
        this.submissionDao = submissionDao;
    }

    public TeacherSubmissionPage list(long teacherId, Long problemId, String studentAccount,
                                      JudgeStatus status, int page) {
        if (problemId != null) {
            TeacherAccess.requireProblem(problemDao, teacherId, problemId);
        }
        int safePage = Math.max(page, 1);
        long total = submissionDao.countForTeacher(teacherId, problemId, studentAccount, status);
        List<TeacherSubmissionView> items = submissionDao.listForTeacher(teacherId, problemId,
                studentAccount, status, PAGE_SIZE, (safePage - 1) * PAGE_SIZE);
        return new TeacherSubmissionPage(safePage, PAGE_SIZE, total, items);
    }

    public TeacherSubmissionDetail detail(long teacherId, long submissionId) {
        Submission submission = submissionDao.findById(submissionId)
                .orElseThrow(() -> new ApiException(ErrorCode.SUBMISSION_NOT_FOUND));
        TeacherAccess.requireProblem(problemDao, teacherId, submission.problemId());
        TeacherSubmissionView view = submissionDao.findForTeacher(teacherId, submissionId)
                .orElseThrow(() -> new ApiException(ErrorCode.AUTH_FORBIDDEN));

        Optional<JudgeRecord> record = submissionDao.findLatestJudgeRecord(submissionId);
        if (record.isEmpty()) {
            return new TeacherSubmissionDetail(view, submission.code(), List.of());
        }
        Map<Integer, TestCase> casesByNo = new HashMap<>();
        for (TestCase testCase : problemDao.listTestCases(submission.versionId())) {
            casesByNo.put(testCase.caseNo(), testCase);
        }
        List<TeacherSubmissionDetail.HiddenCaseView> cases = new ArrayList<>();
        for (CaseResult result : submissionDao.findCaseResults(record.get().id())) {
            TestCase testCase = casesByNo.get(result.caseNo());
            cases.add(new TeacherSubmissionDetail.HiddenCaseView(result.caseNo(),
                    result.status().name(), result.elapsedMs(), result.heapPeakMb(),
                    result.rssPeakMb(), result.reasonCode(),
                    testCase == null ? null : testCase.inputText(),
                    testCase == null ? null : testCase.expectedOutput()));
        }
        return new TeacherSubmissionDetail(view, submission.code(), cases);
    }
}
