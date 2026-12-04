package com.ojsystem.server.judge.sandbox;

import java.nio.file.Path;
import java.util.List;

/**
 * 判题沙箱执行后端（D-007）：编译一次源码、运行一个用例或一个 Java 校验器。
 *
 * <p>实现分为进程级（{@link ProcessSandbox}）与容器级（{@link ContainerSandbox}）。
 * 上层 {@code JudgeEngine} 只依赖本接口，可在配置中切换后端。</p>
 */
public interface Sandbox {

    SandboxReadiness readiness();

    SandboxResult compileSubmission(Path workRoot, String source, long taskId);

    SandboxResult runCase(Path workRoot, int caseNo, String input, int timeLimitMs,
                          int memoryLimitMb, long taskId);

    SandboxResult compileChecker(Path workRoot, String source, long taskId);

    SandboxResult runChecker(Path workRoot, int caseNo, String input, String userOutput,
                             String expectedOutput, long taskId);

    /** 按角色目录编译教师脚本（generator / reference / checker），互不覆盖。 */
    SandboxResult compileProgram(Path workRoot, String role, String fileName, String source,
                                 long taskId);

    /** 按角色目录运行教师脚本；stdin 为 null 时不连接标准输入。 */
    SandboxResult runProgram(Path workRoot, String role, String mainClass, List<String> args,
                             String stdin, int timeLimitMs, int memoryLimitMb,
                             int outputLimitBytes, long taskId);

    /**
     * 运行输入生成器；工作目录为 outputDir，生成器可在其中写出 1.in、2.in 等输入文件。
     * 运行结束后由调用方读取这些文件。
     */
    SandboxResult runGenerator(Path workRoot, String mainClass, List<String> args,
                               Path outputDir, int timeLimitMs, int memoryLimitMb,
                               int outputLimitBytes, long taskId);
}
