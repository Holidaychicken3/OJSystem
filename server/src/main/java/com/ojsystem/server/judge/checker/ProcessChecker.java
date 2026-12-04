package com.ojsystem.server.judge.checker;

import com.ojsystem.common.model.TestCase;
import com.ojsystem.server.judge.sandbox.Sandbox;
import com.ojsystem.server.judge.sandbox.SandboxResult;
import com.ojsystem.server.judge.sandbox.SandboxStatus;
import java.nio.file.Path;

/**
 * Java 校验器进程：以 {@code Checker <input> <userOut> <expected>} 运行。
 * 退出码 0 通过、1 失败、其他或超时视为校验器故障（FR-J-05.6）。
 */
public final class ProcessChecker implements Checker {

    private final Sandbox sandbox;
    private final String source;
    private boolean compiled;
    private String compileFailure;

    public ProcessChecker(Sandbox sandbox, String source) {
        this.sandbox = sandbox;
        this.source = source;
    }

    @Override
    public CheckOutcome check(TestCase testCase, String userOutput, Path workRoot, long taskId) {
        if (!compiled) {
            SandboxResult result = sandbox.compileChecker(workRoot, source, taskId);
            if (!result.compiled()) {
                compileFailure = result.diagnostics().isEmpty()
                        ? result.reasonCode()
                        : String.join(" | ", result.diagnostics());
                return CheckOutcome.systemError("校验器编译失败：" + compileFailure);
            }
            compiled = true;
        }
        SandboxResult result = sandbox.runChecker(workRoot, testCase.caseNo(),
                testCase.inputText(), userOutput, testCase.expectedOutput(), taskId);
        if (result.status() == SandboxStatus.OK) {
            return CheckOutcome.pass();
        }
        if (result.status() == SandboxStatus.RUNTIME_ERROR && result.exitCode() == 1) {
            return CheckOutcome.fail();
        }
        return CheckOutcome.systemError("校验器执行失败：" + result.status() + "/"
                + result.reasonCode() + " " + result.stderrTail());
    }
}
