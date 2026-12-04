package com.ojsystem.server.judge;

import com.ojsystem.common.model.JudgeStatus;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * 提交状态机（需求 7.2）。只允许白名单流转，非法流转抛 {@link IllegalTransitionException}。
 *
 * <p>{@code SYSTEM_ERROR} 可作为未完成状态的异常目标（FR-J-07.4）；终态不可再流转。</p>
 */
public final class JudgeStateMachine {

    private static final Map<JudgeStatus, Set<JudgeStatus>> ALLOWED = new EnumMap<>(JudgeStatus.class);

    static {
        ALLOWED.put(JudgeStatus.CREATED, EnumSet.of(JudgeStatus.QUEUED));
        ALLOWED.put(JudgeStatus.QUEUED,
                EnumSet.of(JudgeStatus.COMPILING, JudgeStatus.SYSTEM_ERROR));
        ALLOWED.put(JudgeStatus.COMPILING,
                EnumSet.of(JudgeStatus.RUNNING, JudgeStatus.COMPILE_ERROR, JudgeStatus.SYSTEM_ERROR));
        ALLOWED.put(JudgeStatus.RUNNING,
                EnumSet.of(JudgeStatus.JUDGING, JudgeStatus.TIME_LIMIT_EXCEEDED,
                        JudgeStatus.MEMORY_LIMIT_EXCEEDED, JudgeStatus.RUNTIME_ERROR,
                        JudgeStatus.SYSTEM_ERROR));
        ALLOWED.put(JudgeStatus.JUDGING,
                EnumSet.of(JudgeStatus.ACCEPTED, JudgeStatus.WRONG_ANSWER, JudgeStatus.SYSTEM_ERROR));
        ALLOWED.put(JudgeStatus.SYSTEM_ERROR, EnumSet.of(JudgeStatus.QUEUED));
        ALLOWED.put(JudgeStatus.ACCEPTED, EnumSet.noneOf(JudgeStatus.class));
        ALLOWED.put(JudgeStatus.WRONG_ANSWER, EnumSet.noneOf(JudgeStatus.class));
        ALLOWED.put(JudgeStatus.TIME_LIMIT_EXCEEDED, EnumSet.noneOf(JudgeStatus.class));
        ALLOWED.put(JudgeStatus.MEMORY_LIMIT_EXCEEDED, EnumSet.noneOf(JudgeStatus.class));
        ALLOWED.put(JudgeStatus.RUNTIME_ERROR, EnumSet.noneOf(JudgeStatus.class));
        ALLOWED.put(JudgeStatus.COMPILE_ERROR, EnumSet.noneOf(JudgeStatus.class));
    }

    private JudgeStateMachine() {
    }

    public static boolean canTransition(JudgeStatus from, JudgeStatus to) {
        if (from == null || to == null) {
            return false;
        }
        return ALLOWED.getOrDefault(from, Set.of()).contains(to);
    }

    public static void requireTransition(JudgeStatus from, JudgeStatus to) {
        if (!canTransition(from, to)) {
            throw new IllegalTransitionException(from, to);
        }
    }

    public static boolean isTerminal(JudgeStatus status) {
        return status != null && ALLOWED.getOrDefault(status, Set.of()).isEmpty()
                && status != JudgeStatus.SYSTEM_ERROR;
    }
}
