package com.ojsystem.server.teacher;

import com.ojsystem.common.api.CaseFilePayload;
import com.ojsystem.common.crypto.DataHashes;
import com.ojsystem.common.model.DataSourceType;
import com.ojsystem.common.model.TestCase;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 导入输入输出对校验（FR-T-03，R-01）。
 *
 * <p>先收集全部问题再一次性拒绝，保证原子性：调用方只有在没有异常时才写库。</p>
 */
public final class TestCaseImportValidator {

    public static final int MAX_FILE_BYTES = 10 * 1024 * 1024;
    public static final int MAX_CASES = 50;
    private static final Pattern NAME = Pattern.compile("^case([1-9][0-9]*)\\.(in|out)$");

    public List<TestCase> validate(List<CaseFilePayload> files) {
        List<ImportValidationException.Issue> issues = new ArrayList<>();
        if (files == null || files.isEmpty()) {
            throw new ImportValidationException(List.of(new ImportValidationException.Issue(
                    null, "NO_CASES", "未提供任何用例文件")));
        }

        Map<String, byte[]> byName = new HashMap<>();
        Set<String> seen = new HashSet<>();
        for (CaseFilePayload file : files) {
            String name = file == null ? null : file.name();
            if (name == null || name.isBlank()) {
                issues.add(new ImportValidationException.Issue(name, "NAME_INVALID",
                        "文件名不能为空（示例：case1.in / case1.out）"));
                continue;
            }
            if (name.contains("/") || name.contains("\\") || name.contains("..")
                    || name.chars().anyMatch(ch -> ch > 0x7e || ch < 0x21)) {
                issues.add(new ImportValidationException.Issue(name, "NAME_INVALID",
                        name + ": 文件名不符合规范（示例：case1.in / case1.out）"));
                continue;
            }
            Matcher matcher = NAME.matcher(name);
            if (!matcher.matches()) {
                issues.add(new ImportValidationException.Issue(name, "NAME_INVALID",
                        name + ": 文件名不符合规范（示例：case1.in / case1.out）"));
                continue;
            }
            if (!seen.add(name)) {
                issues.add(new ImportValidationException.Issue(name, "NAME_INVALID",
                        name + ": 文件名重复"));
                continue;
            }
            byte[] bytes;
            try {
                bytes = Base64.getDecoder().decode(file.contentBase64() == null
                        ? "" : file.contentBase64());
            } catch (IllegalArgumentException e) {
                issues.add(new ImportValidationException.Issue(name, "ENCODING_INVALID",
                        name + ": 不是合法的 Base64 内容"));
                continue;
            }
            if (bytes.length == 0) {
                issues.add(new ImportValidationException.Issue(name, "EMPTY_FILE",
                        name + ": 文件为空（0 字节）"));
                continue;
            }
            if (bytes.length > MAX_FILE_BYTES) {
                issues.add(new ImportValidationException.Issue(name, "TOO_LARGE",
                        name + ": 超过 10 MB 上限"));
                continue;
            }
            if (!isUtf8(bytes)) {
                issues.add(new ImportValidationException.Issue(name, "ENCODING_INVALID",
                        name + ": 非 UTF-8 编码"));
                continue;
            }
            byName.put(name, bytes);
        }

        Map<Integer, byte[]> inputs = new HashMap<>();
        Map<Integer, byte[]> outputs = new HashMap<>();
        for (Map.Entry<String, byte[]> entry : byName.entrySet()) {
            Matcher matcher = NAME.matcher(entry.getKey());
            if (!matcher.matches()) {
                continue;
            }
            int caseNo = Integer.parseInt(matcher.group(1));
            if ("in".equals(matcher.group(2))) {
                inputs.put(caseNo, entry.getValue());
            } else {
                outputs.put(caseNo, entry.getValue());
            }
        }

        Set<Integer> all = new TreeSet<>();
        all.addAll(inputs.keySet());
        all.addAll(outputs.keySet());
        for (Integer caseNo : all) {
            if (!outputs.containsKey(caseNo)) {
                issues.add(new ImportValidationException.Issue("case" + caseNo + ".out",
                        "MISSING_PAIR", "缺失：case" + caseNo + ".out"));
            } else if (!inputs.containsKey(caseNo)) {
                issues.add(new ImportValidationException.Issue("case" + caseNo + ".out",
                        "EXTRA_FILE", "多余：case" + caseNo + ".out"));
            }
        }
        if (all.size() > MAX_CASES) {
            issues.add(new ImportValidationException.Issue(null, "TOO_MANY_CASES",
                    "用例数 " + all.size() + " 超过上限 " + MAX_CASES));
        }
        if (!issues.isEmpty()) {
            throw new ImportValidationException(issues);
        }

        List<TestCase> cases = new ArrayList<>();
        for (Integer caseNo : new TreeSet<>(inputs.keySet())) {
            String input = new String(inputs.get(caseNo), StandardCharsets.UTF_8);
            String output = new String(outputs.get(caseNo), StandardCharsets.UTF_8);
            cases.add(new TestCase(null, 0L, caseNo, input, output, DataSourceType.IMPORTED,
                    DataHashes.sha256Hex(input), DataHashes.sha256Hex(output)));
        }
        cases.sort(Comparator.comparingInt(TestCase::caseNo));
        return cases;
    }

    private static boolean isUtf8(byte[] bytes) {
        try {
            StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes));
            return true;
        } catch (CharacterCodingException e) {
            return false;
        }
    }

    public TestCaseImportValidator() {
    }
}
