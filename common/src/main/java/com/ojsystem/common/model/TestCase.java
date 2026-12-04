package com.ojsystem.common.model;

/**
 * 测试用例。对应表 test_case，输入与期望输出按用例编号成对固化。
 */
public record TestCase(
        Long id,
        long versionId,
        int caseNo,
        String inputText,
        String expectedOutput,
        DataSourceType source,
        String inputHash,
        String expectedHash) {
}
