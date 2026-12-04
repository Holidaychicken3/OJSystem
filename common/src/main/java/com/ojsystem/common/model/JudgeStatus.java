package com.ojsystem.common.model;

/** 提交与判题总体状态（与需求 7.2 状态机一致）。 */
public enum JudgeStatus {
    CREATED,
    QUEUED,
    COMPILING,
    RUNNING,
    JUDGING,
    ACCEPTED,
    WRONG_ANSWER,
    TIME_LIMIT_EXCEEDED,
    MEMORY_LIMIT_EXCEEDED,
    RUNTIME_ERROR,
    COMPILE_ERROR,
    SYSTEM_ERROR
}
