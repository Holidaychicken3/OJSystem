package com.ojsystem.server.ai;

import com.ojsystem.common.api.AnalysisResultView;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.model.AiAnalysis;
import com.ojsystem.common.model.AnalysisType;
import com.ojsystem.common.model.CaseResult;
import com.ojsystem.common.model.JudgeRecord;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.Submission;
import com.ojsystem.common.model.TestCase;
import com.ojsystem.server.dao.AnalysisDao;
import com.ojsystem.server.dao.ProblemDao;
import com.ojsystem.server.dao.SubmissionDao;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 单条 AI 分析任务的执行：读取提交与判题结果 → 调用模型 → 解析/泄露检查 → 回写状态。
 *
 * <p>只由 {@link AnalysisSupervisor} 的工作线程调用；任何异常都会转成 FAILED，不向外抛出。</p>
 */
public final class AnalysisService {

    private static final Logger log = LoggerFactory.getLogger(AnalysisService.class);

    private final SubmissionDao submissionDao;
    private final ProblemDao problemDao;
    private final AnalysisDao analysisDao;
    private final AiModelClient modelClient;
    private final AiConfig config;
    private final PromptBuilder promptBuilder;
    private final AnalysisResultParser parser;
    private final LeakGuard leakGuard;

    public AnalysisService(SubmissionDao submissionDao, ProblemDao problemDao,
                           AnalysisDao analysisDao, AiModelClient modelClient, AiConfig config) {
        this(submissionDao, problemDao, analysisDao, modelClient, config, new PromptBuilder(),
                new AnalysisResultParser(), new LeakGuard());
    }

    public AnalysisService(SubmissionDao submissionDao, ProblemDao problemDao,
                           AnalysisDao analysisDao, AiModelClient modelClient, AiConfig config,
                           PromptBuilder promptBuilder, AnalysisResultParser parser,
                           LeakGuard leakGuard) {
        this.submissionDao = submissionDao;
        this.problemDao = problemDao;
        this.analysisDao = analysisDao;
        this.modelClient = modelClient;
        this.config = config;
        this.promptBuilder = promptBuilder;
        this.parser = parser;
        this.leakGuard = leakGuard;
    }

    public void process(AiAnalysis task) {
        long startNanos = System.nanoTime();
        try {
            Optional<Submission> submissionOpt = submissionDao.findById(task.submissionId());
            if (submissionOpt.isEmpty()) {
                analysisDao.markFailed(task.id(),
                        failedJson("AI_UNAVAILABLE", "提交不存在"), elapsed(startNanos));
                return;
            }
            Submission submission = submissionOpt.get();
            Optional<ProblemVersion> versionOpt =
                    problemDao.findVersionById(submission.versionId());
            Optional<Problem> problemOpt = problemDao.findById(submission.problemId());
            if (versionOpt.isEmpty() || problemOpt.isEmpty()) {
                analysisDao.markFailed(task.id(),
                        failedJson("AI_UNAVAILABLE", "题目或版本不存在"), elapsed(startNanos));
                return;
            }
            ProblemVersion version = versionOpt.get();
            Problem problem = problemOpt.get();
            Optional<JudgeRecord> recordOpt = submissionDao.findLatestJudgeRecord(submission.id());
            JudgeRecord record = recordOpt.orElse(null);
            List<CaseResult> caseResults = record == null
                    ? List.of() : submissionDao.findCaseResults(record.id());

            if (!config.enabled()) {
                analysisDao.markFailed(task.id(), failedJson("AI_DISABLED", "AI 分析已停用"),
                        elapsed(startNanos));
                return;
            }
            if (!config.configured()) {
                analysisDao.markFailed(task.id(), failedJson("AI_NOT_CONFIGURED", "AI 分析未配置"),
                        elapsed(startNanos));
                return;
            }

            AnalysisRequest request = task.analysisType() == AnalysisType.TEACHING_SUMMARY
                    ? promptBuilder.teachingRequest(problem, version, submission, record, caseResults,
                            config.maxInputChars())
                    : promptBuilder.studentRequest(problem, version, submission, record, caseResults,
                            config.maxInputChars());

            AnalysisCompletion completion = modelClient.complete(request);
            AnalysisResultView parsed = parser.parse(completion.rawText(),
                    PromptBuilder.codeLineCount(submission.code()));
            if ("FAILED".equals(parsed.parseStatus())) {
                analysisDao.markFailed(task.id(), Json.write(parsed), completion.elapsedMs());
                return;
            }
            List<TestCase> hiddenCases = problemDao.listTestCases(version.id());
            if (leakGuard.leaks(parsed, hiddenCases)) {
                log.warn("AI output rejected for hidden case leak | submissionId={} | problemId={}",
                        submission.id(), submission.problemId());
                analysisDao.markFailed(task.id(),
                        failedJson("OUTPUT_LEAK", "模型输出包含隐藏用例信息，已丢弃"),
                        completion.elapsedMs());
                return;
            }
            analysisDao.markSucceeded(task.id(), Json.write(parsed), completion.modelId(),
                    completion.elapsedMs());
        } catch (AiCallException e) {
            long elapsed = elapsed(startNanos);
            if ("AI_TIMEOUT".equals(e.errorCode())) {
                analysisDao.markTimeout(task.id(), failedJson(e.errorCode(), e.getMessage()), elapsed);
            } else {
                analysisDao.markFailed(task.id(), failedJson(e.errorCode(), e.getMessage()), elapsed);
            }
            log.warn("AI analysis failed | analysisId={} | submissionId={} | errorCode={}"
                            + " | message={} | elapsedMs={}",
                    task.id(), task.submissionId(), e.errorCode(), e.getMessage(), elapsed);
        } catch (RuntimeException e) {
            long elapsed = elapsed(startNanos);
            analysisDao.markFailed(task.id(), failedJson("AI_UNAVAILABLE", "AI 分析暂不可用"),
                    elapsed);
            log.warn("AI analysis error | analysisId={} | submissionId={} | elapsedMs={}",
                    task.id(), task.submissionId(), elapsed, e);
        }
    }

    private String failedJson(String errorCode, String message) {
        return Json.write(parser.failureEnvelope(errorCode, message));
    }

    private static long elapsed(long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }
}
