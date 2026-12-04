package com.ojsystem.common.api;

import java.util.List;

/** 生成结果。aggregateHash 为按 caseNo 升序拼接输入哈希后的整体哈希。 */
public record GenerateResultView(
        int caseCount,
        Long randomSeed,
        String aggregateHash,
        List<GenerateCaseView> cases) {
}
