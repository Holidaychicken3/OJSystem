package com.ojsystem.common.crypto;

import com.ojsystem.common.model.TestCase;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;

/**
 * 题目数据哈希：逐用例哈希与整体聚合哈希，用于固化与篡改检测（FR-T-09）。
 *
 * <p>聚合口径：按 caseNo 升序，依次拼接 {@code caseNo + "\n" + inputHash + "\n" +
 * expectedHash + "\n"}，再对拼接结果取 SHA-256。哈希始终基于文本内容重新计算，
 * 不信任数据库中的旧哈希列，因此篡改期望输出一定会被发现。</p>
 */
public final class DataHashes {

    private static final String ALGORITHM = "SHA-256";

    public static String sha256Hex(String text) {
        return sha256Hex(text == null ? new byte[0] : text.getBytes(StandardCharsets.UTF_8));
    }

    public static String sha256Hex(byte[] data) {
        try {
            MessageDigest digest = MessageDigest.getInstance(ALGORITHM);
            return HexFormat.of().formatHex(digest.digest(data));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    public static String aggregate(List<TestCase> cases) {
        List<TestCase> ordered = new ArrayList<>(cases);
        ordered.sort(Comparator.comparingInt(TestCase::caseNo));
        StringBuilder builder = new StringBuilder();
        for (TestCase testCase : ordered) {
            builder.append(testCase.caseNo()).append('\n')
                    .append(sha256Hex(testCase.inputText())).append('\n')
                    .append(sha256Hex(testCase.expectedOutput())).append('\n');
        }
        return sha256Hex(builder.toString());
    }

    public static boolean isSha256(String value) {
        return value != null && value.matches("[0-9a-f]{64}");
    }

    private DataHashes() {
    }
}
