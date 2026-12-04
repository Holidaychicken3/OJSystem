package com.ojsystem.common.api;

/** 导入后的用例摘要，不含内容。 */
public record ImportedCaseView(
        int caseNo,
        int inputBytes,
        int expectedBytes,
        String inputHash,
        String expectedHash) {
}
