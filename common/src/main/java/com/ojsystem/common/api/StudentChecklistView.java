package com.ojsystem.common.api;

import java.util.List;

/** 学生自查清单（FR-L-02）。 */
public record StudentChecklistView(
        long generatedAt,
        List<Item> items) {

    /** 单个错误分类的聚合条目。 */
    public record Item(
            String category,
            String label,
            String suggestion,
            int count,
            long lastSubmissionId,
            long lastSubmittedAt) {
    }
}
