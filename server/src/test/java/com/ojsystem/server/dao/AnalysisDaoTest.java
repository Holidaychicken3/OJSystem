package com.ojsystem.server.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.model.AiAnalysis;
import com.ojsystem.common.model.AnalysisStatus;
import com.ojsystem.common.model.AnalysisType;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.Submission;
import com.ojsystem.common.model.User;
import com.ojsystem.server.db.Fixtures;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** S7 任务 2：ai_analysis 队列状态机与缓存键幂等。 */
class AnalysisDaoTest extends DaoTestSupport {

    private UserDao userDao;
    private ProblemDao problemDao;
    private SubmissionDao submissionDao;
    private AnalysisDao analysisDao;
    private Seed seed;

    @BeforeEach
    void setUpDaos() {
        userDao = new UserDao(provider);
        problemDao = new ProblemDao(provider);
        submissionDao = new SubmissionDao(provider);
        analysisDao = new AnalysisDao(provider);
        User teacher = userDao.insert(Fixtures.user("T1001", Role.TEACHER, null));
        User student = userDao.insert(Fixtures.user("20230001", Role.STUDENT, "计算机2301"));
        Problem problem = problemDao.insert(Fixtures.problem(teacher.id(), "A+B"));
        ProblemVersion version = problemDao.publishVersion(
                Fixtures.version(problem.id(), teacher.id(), 1, 1), Fixtures.cases(1), null);
        Submission submission = submissionDao.insert(Fixtures.submission(
                student.id(), problem.id(), version.id(), "code", "hash-1"));
        seed = new Seed(version, submission);
    }

    @Test
    void insertPendingIsIdempotent() {
        AiAnalysis first = pending("STUDENT:1:hash-1");
        AiAnalysis second = pending("STUDENT:1:hash-1");

        assertEquals(first.id(), second.id());
        assertEquals(AnalysisStatus.PENDING, second.status());
        assertEquals(1, analysisDao.findBySubmission(seed.submission.id()).size());
    }

    @Test
    void claimOnlySucceedsOnce() {
        AiAnalysis task = pending("STUDENT:1:hash-1");

        List<AiAnalysis> claimed = analysisDao.claimNextPending(5);
        assertEquals(1, claimed.size());
        assertEquals(AnalysisStatus.RUNNING, claimed.get(0).status());
        assertEquals(task.id(), claimed.get(0).id());
        assertTrue(analysisDao.claimNextPending(5).isEmpty());
        assertEquals(AnalysisStatus.RUNNING,
                analysisDao.findById(task.id()).orElseThrow().status());
    }

    @Test
    void marksAndResetsTerminalStates() {
        AiAnalysis task = pending("STUDENT:1:hash-1");
        analysisDao.claimNextPending(1);
        analysisDao.markSucceeded(task.id(), "{\"parseStatus\":\"OK\"}", "model-1", 123);

        AiAnalysis succeeded = analysisDao.findLatestBySubmission(seed.submission.id(),
                AnalysisType.STUDENT_ANALYSIS).orElseThrow();
        assertEquals(AnalysisStatus.SUCCEEDED, succeeded.status());
        assertEquals("model-1", succeeded.modelId());
        assertEquals(123, succeeded.elapsedMs());
        assertFalse(analysisDao.resetForRetry(task.id()));

        AiAnalysis second = analysisDao.insertPending(seed.submission.id(), seed.version.id(),
                "hash-2", AnalysisType.STUDENT_ANALYSIS, "STUDENT:1:hash-2", null);
        analysisDao.markFailed(second.id(), "{\"parseStatus\":\"FAILED\"}", 50);
        assertTrue(analysisDao.resetForRetry(second.id()));
        AiAnalysis reset = analysisDao.findById(second.id()).orElseThrow();
        assertEquals(AnalysisStatus.PENDING, reset.status());
        assertNull(reset.resultJson());
        assertNull(reset.modelId());
        assertEquals(0, reset.elapsedMs());
    }

    @Test
    void resetRunningToPendingOnStartup() {
        AiAnalysis task = pending("STUDENT:1:hash-1");
        analysisDao.claimNextPending(1);
        assertEquals(1, analysisDao.resetRunningToPending());
        assertEquals(AnalysisStatus.PENDING,
                analysisDao.findById(task.id()).orElseThrow().status());
    }

    @Test
    void concurrentInsertsCreateSingleRow() throws Exception {
        int threads = 5;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        List<AiAnalysis> results = new ArrayList<>();
        synchronized (results) {
            for (int i = 0; i < threads; i++) {
                pool.submit(() -> {
                    try {
                        start.await();
                        AiAnalysis analysis = new AnalysisDao(provider).insertPending(
                                seed.submission.id(), seed.version.id(), "hash-1",
                                AnalysisType.STUDENT_ANALYSIS, "STUDENT:1:hash-1", null);
                        synchronized (results) {
                            results.add(analysis);
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        done.countDown();
                    }
                });
            }
        }
        start.countDown();
        assertTrue(done.await(10, TimeUnit.SECONDS));
        pool.shutdownNow();

        assertEquals(threads, results.size());
        long distinctIds = results.stream().map(AiAnalysis::id).distinct().count();
        assertEquals(1, distinctIds);
        assertEquals(1, analysisDao.findBySubmission(seed.submission.id()).size());
        assertNotNull(results.get(0).id());
    }

    @Test
    void findsByVersionAndType() {
        pending("STUDENT:1:hash-1");
        AiAnalysis teaching = analysisDao.insertPending(seed.submission.id(), seed.version.id(),
                "hash-1", AnalysisType.TEACHING_SUMMARY, "TEACHING:1:1:hash-1", null);

        List<AiAnalysis> analyses = analysisDao.findByVersionAndType(seed.version.id(),
                AnalysisType.TEACHING_SUMMARY);
        assertEquals(1, analyses.size());
        assertEquals(teaching.id(), analyses.get(0).id());
    }

    private AiAnalysis pending(String cacheKey) {
        return analysisDao.insertPending(seed.submission.id(), seed.version.id(), "hash-1",
                AnalysisType.STUDENT_ANALYSIS, cacheKey, null);
    }

    private record Seed(ProblemVersion version, Submission submission) {
    }
}
