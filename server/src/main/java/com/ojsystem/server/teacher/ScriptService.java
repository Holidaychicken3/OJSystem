package com.ojsystem.server.teacher;

import com.ojsystem.common.api.ErrorCode;
import com.ojsystem.common.api.ScriptPayload;
import com.ojsystem.common.crypto.DataHashes;
import com.ojsystem.common.model.DataSourceType;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.ScriptInfo;
import com.ojsystem.common.model.ScriptRole;
import com.ojsystem.common.model.VersionStatus;
import com.ojsystem.server.dao.ProblemDao;
import com.ojsystem.server.http.ApiException;
import com.ojsystem.server.judge.sandbox.Sandbox;
import com.ojsystem.server.judge.sandbox.SandboxResult;
import com.ojsystem.server.judge.sandbox.SandboxStatus;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** 教师脚本上传、格式校验与编译（FR-T-05，R-02）。 */
public final class ScriptService {

    public static final int MAX_SCRIPT_BYTES = 256 * 1024;

    private final ProblemDao problemDao;
    private final Sandbox sandbox;

    public ScriptService(ProblemDao problemDao, Sandbox sandbox) {
        this.problemDao = problemDao;
        this.sandbox = sandbox;
    }

    public ProblemVersion upload(long teacherId, long versionId, String roleText,
                                 ScriptPayload payload) {
        ProblemVersion version = TeacherAccess.requireVersion(problemDao, teacherId, versionId);
        TeacherAccess.requireDraft(version);
        ScriptRole role = parseRole(roleText);
        if (version.dataSource() == DataSourceType.IMPORTED && role != ScriptRole.CHECKER) {
            throw new ApiException(ErrorCode.SCRIPT_VALIDATION_FAILED,
                    "导入模式只允许上传校验器");
        }
        if (payload == null) {
            throw new ApiException(ErrorCode.SCRIPT_VALIDATION_FAILED, "请求体不能为空");
        }
        String fileName = payload.fileName();
        validateFileName(fileName);

        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(payload.contentBase64() == null
                    ? "" : payload.contentBase64());
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.SCRIPT_VALIDATION_FAILED,
                    fileName + ": 不是合法的 Base64 内容");
        }
        if (bytes.length == 0) {
            throw new ApiException(ErrorCode.SCRIPT_VALIDATION_FAILED, fileName + ": 文件为空");
        }
        if (bytes.length > MAX_SCRIPT_BYTES) {
            throw new ApiException(ErrorCode.SCRIPT_VALIDATION_FAILED,
                    fileName + ": 超过 256 KB 上限");
        }
        String source = strictUtf8(bytes, fileName);
        if (JavaSource.hasPackage(source)) {
            throw new ApiException(ErrorCode.SCRIPT_VALIDATION_FAILED,
                    fileName + ": 不允许 package 声明");
        }
        String mainClass = JavaSource.mainClass(fileName, source);

        Path workRoot = null;
        try {
            workRoot = Files.createTempDirectory("oj-script-");
            SandboxResult result = sandbox.compileProgram(workRoot,
                    role.name().toLowerCase(), fileName, source, versionId);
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
        } catch (IOException e) {
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE, "创建脚本工作目录失败");
        } finally {
            deleteRecursively(workRoot);
        }

        ScriptInfo info = new ScriptInfo(fileName, bytes.length,
                DataHashes.sha256Hex(bytes));
        ProblemVersion updated = version.withScript(role, info, source)
                .withCheck(false, null, false, null).withFrozen(null, null, VersionStatus.DRAFT);
        if (version.dataSource() == DataSourceType.GENERATED && role != ScriptRole.CHECKER) {
            problemDao.replaceTestCases(versionId, List.of(), 0);
        }
        if (!problemDao.updateVersion(updated)) {
            throw new ApiException(ErrorCode.VERSION_STATE_INVALID);
        }
        ProblemVersion saved = problemDao.findVersionById(versionId)
                .orElseThrow(() -> new ApiException(ErrorCode.TEACHER_VERSION_NOT_FOUND));
        // mainClass 在编译阶段已验证；保留在日志里便于定位入口。
        org.slf4j.LoggerFactory.getLogger(ScriptService.class)
                .debug("Script uploaded | versionId={} | role={} | file={} | main={}",
                        versionId, role, fileName, mainClass);
        return saved;
    }

    private static ScriptRole parseRole(String roleText) {
        try {
            return ScriptRole.valueOf(roleText == null ? "" : roleText.toUpperCase());
        } catch (IllegalArgumentException e) {
            throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST,
                    "role 必须为 generator、reference 或 checker");
        }
    }

    private static void validateFileName(String fileName) {
        if (fileName == null || fileName.isBlank() || !fileName.endsWith(".java")
                || fileName.contains("/") || fileName.contains("\\") || fileName.contains("..")
                || fileName.length() > 128) {
            throw new ApiException(ErrorCode.SCRIPT_VALIDATION_FAILED,
                    "文件名必须是单个 .java 文件（不超过 128 字符），且不含路径分隔符");
        }
    }

    private static String strictUtf8(byte[] bytes, String fileName) {
        try {
            return StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            throw new ApiException(ErrorCode.SCRIPT_VALIDATION_FAILED,
                    fileName + ": 非 UTF-8 编码");
        }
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
            // 工作目录在系统临时目录，失败不阻断业务
        }
    }
}
