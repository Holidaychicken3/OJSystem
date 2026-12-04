package com.ojsystem.server.student;

import com.ojsystem.common.api.AnalysisTaskView;
import com.ojsystem.common.api.ErrorCode;
import com.ojsystem.common.model.AiAnalysis;
import com.ojsystem.common.model.AnalysisStatus;
import com.ojsystem.common.model.AnalysisType;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Submission;
import com.ojsystem.server.ai.AnalysisViews;
import com.ojsystem.server.dao.AnalysisDao;
import com.ojsystem.server.dao.SubmissionDao;
import com.ojsystem.server.http.ApiException;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Optional;
import java.util.Set;

/**
 * 学生按需缺陷分析（FR-A-01、FR-A-03、FR-S-07.3..07.5）。
 *
 * <p>只做归属/状态校验与任务入队，不在 HTTP 线程调用模型。</p>
 */
public final class StudentAnalysisService {

    private static final Set<JudgeStatus> APPLICABLE = EnumSet.of(
            JudgeStatus.WRONG_ANSWER,
            JudgeStatus.TIME_LIMIT_EXCEEDED,
            JudgeStatus.MEMORY_LIMIT_EXCEEDED,
            JudgeStatus.RUNTIME_ERROR,
            JudgeStatus.COMPILE_ERROR);

    private final SubmissionDao submissionDao;
    private final AnalysisDao analysisDao;

    public StudentAnalysisService(SubmissionDao submissionDao, AnalysisDao analysisDao) {
        this.submissionDao = submissionDao;
        this.analysisDao = analysisDao;
    }

    /** 创建/复用分析任务；accepted=true 表示新建或重置为 PENDING（HTTP 202）。 */
    public AnalysisTaskResponse request(long studentId, long submissionId) {
        Submission submission = requireOwned(studentId, submissionId);
        if (!APPLICABLE.contains(submission.status())) {
            throw new ApiException(ErrorCode.ANALYSIS_NOT_APPLICABLE);
        }
        String cacheKey = "STUDENT:" + submission.id() + ":" + submission.codeHash();
        Optional<AiAnalysis> existing = analysisDao.findByCacheKey(cacheKey);
        if (existing.isEmpty()) {
            AiAnalysis created = analysisDao.insertPending(submission.id(),
                    submission.versionId(), submission.codeHash(), AnalysisType.STUDENT_ANALYSIS,
                    cacheKey, Instant.now());
            return new AnalysisTaskResponse(AnalysisViews.task(created, false), true);
        }
        AiAnalysis analysis = existing.get();
        if (analysis.status() == AnalysisStatus.SUCCEEDED) {
            return new AnalysisTaskResponse(AnalysisViews.task(analysis, true), false);
        }
        if (analysis.status() == AnalysisStatus.PENDING
                || analysis.status() == AnalysisStatus.RUNNING) {
            return new AnalysisTaskResponse(AnalysisViews.task(analysis, false), false);
        }
        boolean reset = analysisDao.resetForRetry(analysis.id());
        AiAnalysis latest = analysisDao.findByCacheKey(cacheKey).orElse(analysis);
        return new AnalysisTaskResponse(AnalysisViews.task(latest, false), reset);
    }

    public AnalysisTaskView get(long studentId, long submissionId) {
        requireOwned(studentId, submissionId);
        AiAnalysis analysis = analysisDao.findLatestBySubmission(submissionId,
                        AnalysisType.STUDENT_ANALYSIS)
                .orElseThrow(() -> new ApiException(ErrorCode.ANALYSIS_NOT_FOUND));
        return AnalysisViews.task(analysis, analysis.status() == AnalysisStatus.SUCCEEDED);
    }

    private Submission requireOwned(long studentId, long submissionId) {
        return submissionDao.findById(submissionId)
                .filter(submission -> submission.studentId() == studentId)
                .orElseThrow(() -> new ApiException(ErrorCode.SUBMISSION_NOT_FOUND));
    }

    public record AnalysisTaskResponse(AnalysisTaskView view, boolean accepted) {
    }
}
