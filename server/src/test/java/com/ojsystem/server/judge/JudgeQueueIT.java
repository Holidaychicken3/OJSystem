package com.ojsystem.server.judge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.Submission;
import com.ojsystem.common.model.User;
import com.ojsystem.server.dao.SubmissionDao;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.TestDatabase;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class JudgeQueueIT {

    private ConnectionProvider provider;
    private SubmissionDao dao;
    private User student;
    private Problem problem;
    private ProblemVersion version;

    @BeforeAll
    static void prepare() {
        TestDatabase.prepare();
    }

    @BeforeEach
    void setUp() {
        TestDatabase.clearData();
        provider = TestDatabase.provider();
        dao = new SubmissionDao(provider);
        student = JudgeTestSupport.student(provider, "2026001");
        problem = JudgeTestSupport.problem(provider, student.id(), "A+B");
        version = JudgeTestSupport.version(provider, problem.id(), student.id(), 1000, 256,
                "builtin:exact", List.<String[]>of(new String[]{"1 2", "3"}));
    }

    @Test
    void claimsInFifoOrder() {
        Submission first = QueueFixtures.queued(provider, student, problem, version, "first");
        Submission second = QueueFixtures.queued(provider, student, problem, version, "second");

        Submission claimedFirst = dao.claimNextQueued(Instant.now()).orElseThrow();
        Submission claimedSecond = dao.claimNextQueued(Instant.now()).orElseThrow();

        assertEquals(first.id(), claimedFirst.id());
        assertEquals(second.id(), claimedSecond.id());
        assertEquals(JudgeStatus.COMPILING, claimedFirst.status());
        assertTrue(dao.claimNextQueued(Instant.now()).isEmpty());
    }

    @Test
    void resetsInFlightSubmissionsToQueue() {
        Submission submission = QueueFixtures.queued(provider, student, problem, version, "reset");
        assertTrue(dao.updateStatusIfCurrent(submission.id(), JudgeStatus.QUEUED,
                JudgeStatus.RUNNING, Instant.now()));

        assertEquals(1, dao.resetInFlightToQueued(Instant.now()));
        assertEquals(JudgeStatus.QUEUED, dao.findById(submission.id()).orElseThrow().status());
    }

    @Test
    void concurrentClaimsNeverReturnTheSameSubmission() throws Exception {
        QueueFixtures.queued(provider, student, problem, version, "one");
        QueueFixtures.queued(provider, student, problem, version, "two");

        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Callable<Submission> claim = () -> dao.claimNextQueued(Instant.now()).orElseThrow();
            Future<Submission> first = pool.submit(claim);
            Future<Submission> second = pool.submit(claim);
            assertNotEquals(first.get().id(), second.get().id());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void conditionalUpdateDoesNotWriteOnConflict() {
        Submission submission = QueueFixtures.queued(provider, student, problem, version, "illegal");
        assertTrue(dao.updateStatusIfCurrent(submission.id(), JudgeStatus.QUEUED,
                JudgeStatus.COMPILING, Instant.now()));
        assertFalse(dao.updateStatusIfCurrent(submission.id(), JudgeStatus.QUEUED,
                JudgeStatus.ACCEPTED, Instant.now()));
        assertEquals(JudgeStatus.COMPILING, dao.findById(submission.id()).orElseThrow().status());
    }

    private static final class QueueFixtures {
        static Submission queued(ConnectionProvider provider, User student, Problem problem,
                                 ProblemVersion version, String code) {
            return new SubmissionDao(provider).insert(new Submission(null, student.id(),
                    problem.id(), version.id(), "class Main{} /*" + code + "*/",
                    JudgeTestSupport.sha256(code), "java", JudgeStatus.QUEUED, null, null));
        }
    }
}
