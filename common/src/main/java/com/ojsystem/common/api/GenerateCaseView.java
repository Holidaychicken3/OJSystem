package com.ojsystem.common.api;

/** 单个生成用例的摘要。 */
public record GenerateCaseView(int caseNo, long elapsedMs, int inputBytes, String inputHash) {
}
