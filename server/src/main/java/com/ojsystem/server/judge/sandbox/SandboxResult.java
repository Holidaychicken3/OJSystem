package com.ojsystem.server.judge.sandbox;

import java.util.List;

/**
 * 一次沙箱执行的观测结果（只负责执行与观测，不判定答案对错）。
 *
 * @param stdout 已按上限截断的标准输出，供校验器使用；对客户端不可见
 * @param heapPeakMb 取不到时为 null，不以 0 冒充（FR-J-06.5）
 */
public record SandboxResult(
        SandboxStatus status,
        int exitCode,
        long elapsedMs,
        Integer heapPeakMb,
        Integer rssPeakMb,
        String stdout,
        String stdoutHash,
        boolean stdoutTruncated,
        String stdoutTail,
        String stderrTail,
        String reasonCode,
        List<String> diagnostics) {

    public static SandboxResult notReady(String message) {
        return new SandboxResult(SandboxStatus.SANDBOX_NOT_READY, -1, 0L, null, null,
                "", "", false, "", message, "SANDBOX_NOT_READY", List.of());
    }

    public static SandboxResult systemError(String message) {
        return new SandboxResult(SandboxStatus.SYSTEM_ERROR, -1, 0L, null, null,
                "", "", false, "", message, "SYSTEM_ERROR", List.of());
    }

    public boolean compiled() {
        return status == SandboxStatus.COMPILED;
    }

    public boolean ok() {
        return status == SandboxStatus.OK;
    }
}
