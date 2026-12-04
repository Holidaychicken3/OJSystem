package com.ojsystem.server.judge.sandbox;

/** 沙箱执行状态，与技能契约 skills/judge-sandbox.md 保持一致。 */
public enum SandboxStatus {
    COMPILED,
    COMPILE_ERROR,
    OK,
    TIME_LIMIT_EXCEEDED,
    MEMORY_LIMIT_EXCEEDED,
    RUNTIME_ERROR,
    SYSTEM_ERROR,
    SANDBOX_NOT_READY
}
