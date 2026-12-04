package com.ojsystem.server.teacher;

import com.ojsystem.common.api.CaseCheckView;
import com.ojsystem.common.api.CheckResultView;
import com.ojsystem.common.api.ErrorCode;
import com.ojsystem.common.api.FreezeResultView;
import com.ojsystem.common.api.GenerateCaseView;
import com.ojsystem.common.api.GenerateResultView;
import com.ojsystem.common.crypto.DataHashes;
import com.ojsystem.common.model.DataSourceType;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.TestCase;
import com.ojsystem.common.model.VersionStatus;
import com.ojsystem.server.dao.ProblemDao;
import com.ojsystem.server.http.ApiException;
import com.ojsystem.server.judge.sandbox.Sandbox;
import com.ojsystem.server.judge.sandbox.SandboxResult;
import com.ojsystem.server.judge.sandbox.SandboxStatus;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** 生成、校验器一致性检查、参考解体检与数据固化（FR-T-04/07/08/09）。 */
public final class DataPipelineService {

    public static final int MAX_DATA_BYTES = 10 * 1024 * 1024;
    private static final int GENERATOR_TIME_LIMIT_MS = 10_000;
    private static final int SCRIPT_MEMORY_LIMIT_MB = 256;
    private static final int CHECKER_TIME_LIMIT_MS = 5_000;

    private final ProblemDao problemDao;
    private final Sandbox sandbox;

    public DataPipelineService(ProblemDao problemDao, Sandbox sandbox) {
        this.problemDao = problemDao;
        this.sandbox = sandbox;
    }

    public GenerateResultView generate(long teacherId, long versionId) {
        ProblemVersion version = TeacherAccess.requireVersion(problemDao, teacherId, versionId);
        TeacherAccess.requireDraft(version);
        if (version.dataSource() != DataSourceType.GENERATED) {
            throw new ApiException(ErrorCode.VERSION_STATE_INVALID,
                    "只有生成模式可以调用数据生成");
        }
        if (version.generatorSource() == null || version.generatorScript() == null) {
            throw new ApiException(ErrorCode.PRECHECK_FAILED, "生成器尚未上传");
        }
        if (version.caseCount() < 1 || version.caseCount() > TestCaseImportValidator.MAX_CASES) {
            throw new ApiException(ErrorCode.LIMIT_INVALID, "用例数量必须在 1~50 之间");
        }
        if (version.randomSeed() == null) {
            throw new ApiException(ErrorCode.LIMIT_INVALID, "随机种子不能为空");
        }

        Path workRoot = null;
        try {
            workRoot = Files.createTempDirectory("oj-generate-");
            String fileName = version.generatorScript().fileName();
            String mainClass = compile(workRoot, "generator", fileName, version.generatorSource(),
                    versionId);
            Path generatedDir = workRoot.resolve("generated");
            Files.createDirectories(generatedDir);
            List<TestCase> cases = new ArrayList<>();
            List<GenerateCaseView> views = new ArrayList<>();
            int configuredCases = version.caseCount();
            long bulkLimit = 60_000L;
            SandboxResult bulk = sandbox.runGenerator(workRoot, mainClass, List.of(),
                    generatedDir, (int) bulkLimit, SCRIPT_MEMORY_LIMIT_MB,
                    MAX_DATA_BYTES + 1, versionId);
            requireGeneratorOk(bulk);
            int fileCount = 0;
            for (int caseNo = 1; caseNo <= TestCaseImportValidator.MAX_CASES; caseNo++) {
                if (!Files.exists(generatedDir.resolve(caseNo + ".in"))) {
                    break;
                }
                fileCount++;
            }
            if (fileCount > 0) {
                for (int caseNo = 1; caseNo <= fileCount; caseNo++) {
                    addCaseFromFile(cases, views,
                            generatedDir.resolve(caseNo + ".in"), caseNo, bulk.elapsedMs());
                }
            } else {
                // 兼容旧模式：生成器不写文件时，按用例逐个运行并读取标准输出。
                for (int caseNo = 1; caseNo <= configuredCases; caseNo++) {
                    Path inputFile = generatedDir.resolve(caseNo + ".in");
                    Files.deleteIfExists(inputFile);
                    SandboxResult result = sandbox.runGenerator(workRoot, mainClass,
                            List.of(version.randomSeed().toString(), Integer.toString(caseNo),
                                    Integer.toString(configuredCases)),
                            generatedDir, GENERATOR_TIME_LIMIT_MS, SCRIPT_MEMORY_LIMIT_MB,
                            MAX_DATA_BYTES + 1, versionId);
                    requireGeneratorOk(result);
                    addCaseFromResultOrFile(cases, views, inputFile, result, caseNo);
                }
            }
            problemDao.replaceTestCases(versionId, cases, cases.size());
            problemDao.resetChecks(versionId);
            return new GenerateResultView(cases.size(), version.randomSeed(),
                    aggregateInputs(cases), views);
        } catch (IOException e) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE, "创建生成工作目录失败");
        } finally {
            deleteRecursively(workRoot);
        }
    }

    public CheckResultView checkConsistency(long teacherId, long versionId) {
        ProblemVersion version = TeacherAccess.requireVersion(problemDao, teacherId, versionId);
        TeacherAccess.requireDraft(version);
        if (version.checkerSource() == null || version.checkerScript() == null) {
            throw new ApiException(ErrorCode.PRECHECK_FAILED, "校验器尚未上传");
        }
        List<TestCase> cases = problemDao.listTestCases(versionId);
        if (cases.isEmpty()) {
            throw new ApiException(ErrorCode.PRECHECK_FAILED, "测试用例为空");
        }

        Path workRoot = null;
        try {
            workRoot = Files.createTempDirectory("oj-check-");
            SandboxResult compile = sandbox.compileChecker(workRoot, version.checkerSource(),
                    versionId);
            if (compile.status() == SandboxStatus.SANDBOX_NOT_READY
                    || compile.status() == SandboxStatus.SYSTEM_ERROR) {
                throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE,
                        "校验器沙箱不可用：" + compile.stderrTail());
            }
            Instant now = Instant.now();
            if (!compile.compiled()) {
                String message = "编译失败\n" + (compile.diagnostics().isEmpty()
                        ? compile.reasonCode() : String.join("\n", compile.diagnostics()));
                persistChecker(version, false, now);
                return new CheckResultView("CHECKER", false, cases.size(), cases.size(),
                        now.toEpochMilli(), message, List.of());
            }

            List<CaseCheckView> details = new ArrayList<>();
            int failed = 0;
            for (TestCase testCase : cases) {
                SandboxResult result = sandbox.runChecker(workRoot, testCase.caseNo(),
                        testCase.inputText(), testCase.expectedOutput(),
                        testCase.expectedOutput(), versionId);
                boolean passed = result.status() == SandboxStatus.OK;
                String reason = "NONE";
                if (!passed) {
                    failed++;
                    if (result.status() == SandboxStatus.RUNTIME_ERROR
                            && result.exitCode() == 1) {
                        reason = "第 " + testCase.caseNo() + " 组数据与校验器可能不一致";
                    } else if (result.status() == SandboxStatus.TIME_LIMIT_EXCEEDED) {
                        reason = "第 " + testCase.caseNo() + " 组校验器超时";
                    } else {
                        reason = "第 " + testCase.caseNo() + " 组校验器执行失败："
                                + result.status() + "/" + result.reasonCode();
                    }
                }
                details.add(new CaseCheckView(testCase.caseNo(), passed, result.elapsedMs(),
                        result.rssPeakMb(), reason));
            }
            boolean passed = failed == 0;
            persistChecker(version, passed, now);
            return new CheckResultView("CHECKER", passed, cases.size(), failed,
                    now.toEpochMilli(), null, details);
        } catch (IOException e) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE, "创建检查工作目录失败");
        } finally {
            deleteRecursively(workRoot);
        }
    }

    public CheckResultView healthCheck(long teacherId, long versionId) {
        ProblemVersion version = TeacherAccess.requireVersion(problemDao, teacherId, versionId);
        TeacherAccess.requireDraft(version);
        if (version.dataSource() != DataSourceType.GENERATED) {
            throw new ApiException(ErrorCode.VERSION_STATE_INVALID,
                    "导入模式不执行资源体检");
        }
        if (version.referenceSolutionSource() == null || version.referenceScript() == null) {
            throw new ApiException(ErrorCode.PRECHECK_FAILED, "参考解尚未上传");
        }
        List<TestCase> cases = problemDao.listTestCases(versionId);
        if (cases.isEmpty()) {
            throw new ApiException(ErrorCode.PRECHECK_FAILED, "请先生成测试数据");
        }

        Path workRoot = null;
        try {
            workRoot = Files.createTempDirectory("oj-health-");
            String fileName = version.referenceScript().fileName();
            SandboxResult compile = sandbox.compileProgram(workRoot, "reference", fileName,
                    version.referenceSolutionSource(), versionId);
            if (compile.status() == SandboxStatus.SANDBOX_NOT_READY
                    || compile.status() == SandboxStatus.SYSTEM_ERROR) {
                throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE,
                        "参考解沙箱不可用：" + compile.stderrTail());
            }
            Instant now = Instant.now();
            if (!compile.compiled()) {
                String message = compile.diagnostics().isEmpty()
                        ? compile.reasonCode() : String.join("\n", compile.diagnostics());
                persistHealth(version, false, now);
                return new CheckResultView("HEALTH", false, cases.size(), cases.size(),
                        now.toEpochMilli(), message, List.of());
            }
            String mainClass = JavaSource.mainClass(fileName, version.referenceSolutionSource());

            List<CaseCheckView> details = new ArrayList<>();
            List<TestCase> withExpected = new ArrayList<>();
            int failed = 0;
            for (TestCase testCase : cases) {
                SandboxResult result = sandbox.runProgram(workRoot, "reference", mainClass,
                        List.of(), testCase.inputText(), version.timeLimitMs(),
                        version.memoryLimitMb(), MAX_DATA_BYTES + 1, versionId);
                boolean passed = result.status() == SandboxStatus.OK
                        && !result.stdoutTruncated()
                        && result.stdout().getBytes(StandardCharsets.UTF_8).length <= MAX_DATA_BYTES;
                String reason = "NONE";
                if (!passed) {
                    failed++;
                    reason = healthReason(testCase.caseNo(), version, result);
                } else {
                    String expected = result.stdout();
                    withExpected.add(new TestCase(testCase.id(), testCase.versionId(),
                            testCase.caseNo(), testCase.inputText(), expected,
                            testCase.source(), DataHashes.sha256Hex(testCase.inputText()),
                            DataHashes.sha256Hex(expected)));
                }
                Integer measured = result.rssPeakMb() != null
                        ? result.rssPeakMb() : result.heapPeakMb();
                details.add(new CaseCheckView(testCase.caseNo(), passed, result.elapsedMs(),
                        measured, reason));
            }
            boolean passed = failed == 0;
            if (passed) {
                problemDao.replaceTestCases(versionId, withExpected, withExpected.size());
            }
            persistHealth(version, passed, now);
            return new CheckResultView("HEALTH", passed, cases.size(), failed,
                    now.toEpochMilli(), null, details);
        } catch (IOException e) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE, "创建体检工作目录失败");
        } finally {
            deleteRecursively(workRoot);
        }
    }

    public FreezeResultView freeze(long teacherId, long versionId) {
        ProblemVersion version = TeacherAccess.requireVersion(problemDao, teacherId, versionId);
        if (version.status() == VersionStatus.PUBLISHED) {
            throw new ApiException(ErrorCode.PROBLEM_PUBLISHED_READONLY);
        }
        List<TestCase> cases = problemDao.listTestCases(versionId);
        if (cases.isEmpty() || cases.size() != version.caseCount()) {
            throw new ApiException(ErrorCode.PRECHECK_FAILED, "用例数量与版本不一致");
        }
        if (version.status() == VersionStatus.CHECKED) {
            String existing = DataHashes.aggregate(cases);
            if (existing.equals(version.dataHash())) {
                return new FreezeResultView(versionId, cases.size(), existing,
                        version.frozenAt() == null ? Instant.now().toEpochMilli()
                                : version.frozenAt().toEpochMilli());
            }
            throw new ApiException(ErrorCode.VERSION_STATE_INVALID,
                    "已固化数据与当前用例不一致，请先重新编辑");
        }
        if (version.dataSource() != DataSourceType.GENERATED && !version.checkerCheckPassed()) {
            throw new ApiException(ErrorCode.PRECHECK_FAILED, "尚未通过一致性检查");
        }
        if (version.dataSource() == DataSourceType.GENERATED && !version.healthCheckPassed()) {
            throw new ApiException(ErrorCode.PRECHECK_FAILED, "尚未通过资源体检");
        }

        List<TestCase> rehashed = new ArrayList<>();
        for (TestCase testCase : cases) {
            rehashed.add(new TestCase(testCase.id(), testCase.versionId(), testCase.caseNo(),
                    testCase.inputText(), testCase.expectedOutput(), testCase.source(),
                    DataHashes.sha256Hex(testCase.inputText()),
                    DataHashes.sha256Hex(testCase.expectedOutput())));
        }
        problemDao.replaceTestCases(versionId, rehashed, rehashed.size());
        String dataHash = DataHashes.aggregate(rehashed);
        Instant now = Instant.now();
        ProblemVersion frozen = version.withFrozen(dataHash, now, VersionStatus.CHECKED);
        if (!problemDao.updateVersion(frozen)) {
            throw new ApiException(ErrorCode.VERSION_STATE_INVALID);
        }
        return new FreezeResultView(versionId, rehashed.size(), dataHash, now.toEpochMilli());
    }

    private String compile(Path workRoot, String role, String fileName, String source,
                           long versionId) {
        SandboxResult result = sandbox.compileProgram(workRoot, role, fileName, source, versionId);
        if (result.status() == SandboxStatus.SANDBOX_NOT_READY
                || result.status() == SandboxStatus.SYSTEM_ERROR) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE,
                    "脚本编译沙箱不可用：" + result.stderrTail());
        }
        if (!result.compiled()) {
            String diagnostics = result.diagnostics().isEmpty()
                    ? result.reasonCode() : String.join("\n", result.diagnostics());
            throw new ApiException(ErrorCode.SCRIPT_VALIDATION_FAILED,
                    fileName + ": 编译失败\n" + diagnostics);
        }
        return JavaSource.mainClass(fileName, source);
    }

    private void persistChecker(ProblemVersion version, boolean passed, Instant at) {
        problemDao.updateVersion(version.withCheck(passed, at, version.healthCheckPassed(),
                version.healthCheckedAt()));
    }

    private void persistHealth(ProblemVersion version, boolean passed, Instant at) {
        problemDao.updateVersion(version.withCheck(version.checkerCheckPassed(),
                version.checkerCheckedAt(), passed, at));
    }

    private static String healthReason(int caseNo, ProblemVersion version, SandboxResult result) {
        if (result.status() == SandboxStatus.TIME_LIMIT_EXCEEDED) {
            return "用例 " + caseNo + " 超时，实测 " + result.elapsedMs() + " ms，限制 "
                    + version.timeLimitMs() + " ms";
        }
        if (result.status() == SandboxStatus.MEMORY_LIMIT_EXCEEDED
                || (result.status() == SandboxStatus.RUNTIME_ERROR
                && result.stderrTail() != null
                && result.stderrTail().contains("OutOfMemoryError"))) {
            Integer peak = result.rssPeakMb() != null ? result.rssPeakMb() : result.heapPeakMb();
            return "用例 " + caseNo + " 内存超限，实测 " + (peak == null ? "未知" : peak + " MB")
                    + "，限制 " + version.memoryLimitMb() + " MB";
        }
        if (result.stdoutTruncated()
                || result.stdout().getBytes(StandardCharsets.UTF_8).length > MAX_DATA_BYTES) {
            return "用例 " + caseNo + " 输出超过 10 MB 上限";
        }
        return "用例 " + caseNo + " 运行失败：" + result.status() + "/" + result.reasonCode()
                + " " + result.stderrTail();
    }

    private void requireGeneratorOk(SandboxResult result) {
        if (result.status() == SandboxStatus.SANDBOX_NOT_READY
                || result.status() == SandboxStatus.SYSTEM_ERROR) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE,
                    "生成沙箱不可用：" + result.stderrTail());
        }
        if (result.status() != SandboxStatus.OK) {
            if (result.status() == SandboxStatus.RUNTIME_ERROR
                    && "OUTPUT_LIMIT".equals(result.reasonCode())) {
                throw new ApiException(ErrorCode.GENERATE_FAILED, "生成器输出超过 10 MB 上限");
            }
            throw new ApiException(ErrorCode.GENERATE_FAILED,
                    "生成器运行失败：exit=" + result.exitCode() + " " + result.status() + "/"
                            + result.reasonCode() + " " + result.stderrTail());
        }
    }

    private void addCaseFromFile(List<TestCase> cases, List<GenerateCaseView> views,
                                 Path inputFile, int caseNo, long elapsedMs) throws IOException {
        long size = Files.size(inputFile);
        if (size > MAX_DATA_BYTES) {
            throw new ApiException(ErrorCode.GENERATE_FAILED,
                    "用例 " + caseNo + " 输出超过 10 MB 上限");
        }
        addGeneratedCase(cases, views, caseNo, Files.readString(inputFile,
                StandardCharsets.UTF_8), (int) size, elapsedMs);
    }

    private void addCaseFromResultOrFile(List<TestCase> cases, List<GenerateCaseView> views,
                                         Path inputFile, SandboxResult result, int caseNo)
            throws IOException {
        if (Files.exists(inputFile)) {
            addCaseFromFile(cases, views, inputFile, caseNo, result.elapsedMs());
            return;
        }
        int bytes = result.stdout().getBytes(StandardCharsets.UTF_8).length;
        if (result.stdoutTruncated() || bytes > MAX_DATA_BYTES) {
            throw new ApiException(ErrorCode.GENERATE_FAILED,
                    "用例 " + caseNo + " 输出超过 10 MB 上限");
        }
        addGeneratedCase(cases, views, caseNo, result.stdout(), bytes, result.elapsedMs());
    }

    private void addGeneratedCase(List<TestCase> cases, List<GenerateCaseView> views, int caseNo,
                                  String input, int bytes, long elapsedMs) {
        cases.add(new TestCase(null, 0L, caseNo, input, "", DataSourceType.GENERATED,
                DataHashes.sha256Hex(input), null));
        views.add(new GenerateCaseView(caseNo, elapsedMs, bytes, DataHashes.sha256Hex(input)));
    }

    private static String aggregateInputs(List<TestCase> cases) {
        StringBuilder builder = new StringBuilder();
        for (TestCase testCase : cases) {
            builder.append(testCase.caseNo()).append('\n')
                    .append(testCase.inputHash()).append('\n');
        }
        return DataHashes.sha256Hex(builder.toString());
    }

    private static void deleteRecursively(Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root)) {
            walk.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // 尽力清理
                }
            });
        } catch (IOException ignored) {
            // 临时目录清理失败不影响业务结果
        }
    }
}
