package com.ojsystem.server.judge;

import com.ojsystem.common.model.JudgeStatus;

/** 非法的状态流转；状态机拒绝时抛出，调用方不得写库。 */
public final class IllegalTransitionException extends RuntimeException {

    private final JudgeStatus from;
    private final JudgeStatus to;

    public IllegalTransitionException(JudgeStatus from, JudgeStatus to) {
        super("非法的状态流转：" + from + " -> " + to);
        this.from = from;
        this.to = to;
    }

    public JudgeStatus from() {
        return from;
    }

    public JudgeStatus to() {
        return to;
    }
}
