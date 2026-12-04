package com.ojsystem.server.judge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.model.JudgeStatus;
import java.util.List;
import org.junit.jupiter.api.Test;

class JudgeStateMachineTest {

    private static final List<JudgeStatus[]> LEGAL = List.of(
            new JudgeStatus[]{JudgeStatus.CREATED, JudgeStatus.QUEUED},
            new JudgeStatus[]{JudgeStatus.QUEUED, JudgeStatus.COMPILING},
            new JudgeStatus[]{JudgeStatus.COMPILING, JudgeStatus.RUNNING},
            new JudgeStatus[]{JudgeStatus.COMPILING, JudgeStatus.COMPILE_ERROR},
            new JudgeStatus[]{JudgeStatus.RUNNING, JudgeStatus.JUDGING},
            new JudgeStatus[]{JudgeStatus.RUNNING, JudgeStatus.TIME_LIMIT_EXCEEDED},
            new JudgeStatus[]{JudgeStatus.RUNNING, JudgeStatus.MEMORY_LIMIT_EXCEEDED},
            new JudgeStatus[]{JudgeStatus.RUNNING, JudgeStatus.RUNTIME_ERROR},
            new JudgeStatus[]{JudgeStatus.JUDGING, JudgeStatus.ACCEPTED},
            new JudgeStatus[]{JudgeStatus.JUDGING, JudgeStatus.WRONG_ANSWER},
            new JudgeStatus[]{JudgeStatus.SYSTEM_ERROR, JudgeStatus.QUEUED});

    @Test
    void allowsEveryLegalTransition() {
        for (JudgeStatus[] pair : LEGAL) {
            assertTrue(JudgeStateMachine.canTransition(pair[0], pair[1]),
                    pair[0] + " -> " + pair[1]);
            JudgeStateMachine.requireTransition(pair[0], pair[1]);
        }
    }

    @Test
    void rejectsTransitionsOutsideTheStateMachine() {
        assertIllegal(JudgeStatus.QUEUED, JudgeStatus.ACCEPTED);
        assertIllegal(JudgeStatus.ACCEPTED, JudgeStatus.RUNNING);
        assertIllegal(JudgeStatus.COMPILE_ERROR, JudgeStatus.RUNNING);
        assertIllegal(JudgeStatus.WRONG_ANSWER, JudgeStatus.QUEUED);
        assertIllegal(JudgeStatus.CREATED, JudgeStatus.COMPILING);
    }

    @Test
    void terminalStatesAcceptNoFurtherTransition() {
        for (JudgeStatus terminal : List.of(JudgeStatus.ACCEPTED, JudgeStatus.WRONG_ANSWER,
                JudgeStatus.TIME_LIMIT_EXCEEDED, JudgeStatus.MEMORY_LIMIT_EXCEEDED,
                JudgeStatus.RUNTIME_ERROR, JudgeStatus.COMPILE_ERROR)) {
            assertTrue(JudgeStateMachine.isTerminal(terminal), terminal.name());
            for (JudgeStatus target : JudgeStatus.values()) {
                assertFalse(JudgeStateMachine.canTransition(terminal, target),
                        terminal + " -> " + target);
            }
        }
    }

    @Test
    void systemErrorCanBeEnteredFromUnfinishedStatesAndRetried() {
        for (JudgeStatus from : List.of(JudgeStatus.QUEUED, JudgeStatus.COMPILING,
                JudgeStatus.RUNNING, JudgeStatus.JUDGING)) {
            assertTrue(JudgeStateMachine.canTransition(from, JudgeStatus.SYSTEM_ERROR),
                    from.name());
        }
        assertTrue(JudgeStateMachine.canTransition(JudgeStatus.SYSTEM_ERROR, JudgeStatus.QUEUED));
        assertFalse(JudgeStateMachine.isTerminal(JudgeStatus.SYSTEM_ERROR));
    }

    private static void assertIllegal(JudgeStatus from, JudgeStatus to) {
        assertFalse(JudgeStateMachine.canTransition(from, to), from + " -> " + to);
        assertThrows(IllegalTransitionException.class,
                () -> JudgeStateMachine.requireTransition(from, to));
    }
}
