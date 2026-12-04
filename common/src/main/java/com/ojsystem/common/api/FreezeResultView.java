package com.ojsystem.common.api;

/** 固化结果。 */
public record FreezeResultView(long versionId, int caseCount, String dataHash,
                               long frozenAtMillis) {
}
