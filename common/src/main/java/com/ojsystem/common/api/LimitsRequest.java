package com.ojsystem.common.api;

/**
 * 限制配置。
 *
 * <p>导入模式禁止传 caseCount / randomSeed；生成模式四者必填。</p>
 */
public record LimitsRequest(
        Integer timeLimitMs,
        Integer memoryLimitMb,
        Integer caseCount,
        Long randomSeed) {
}
