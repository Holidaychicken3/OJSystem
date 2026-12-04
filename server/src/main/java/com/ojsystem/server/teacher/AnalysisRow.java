package com.ojsystem.server.teacher;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

/**
 * 教学分析与学生自查共用的扁平行：一条已结束提交及其最新判题记录。
 *
 * @param reasonCodes 最新判题记录的逐用例原因码（逗号分隔，可为空）
 */
public record AnalysisRow(
        long submissionId,
        long studentId,
        long problemId,
        String problemTitle,
        String knowledgePoints,
        String className,
        String status,
        Instant createdAt,
        Integer passedCases,
        Integer totalCases,
        Long elapsedMs,
        String reasonCodes) {

    /** 拆分原因码并去掉空值、NONE 等无信息量的值。 */
    public List<String> reasonCodeList() {
        if (reasonCodes == null || reasonCodes.isBlank()) {
            return List.of();
        }
        return Arrays.stream(reasonCodes.split(","))
                .map(String::trim)
                .filter(code -> !code.isEmpty() && !"NONE".equals(code))
                .toList();
    }
}
