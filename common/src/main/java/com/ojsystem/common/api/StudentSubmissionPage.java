package com.ojsystem.common.api;

import java.util.List;

/** 学生提交历史分页，固定每页 20 条。 */
public record StudentSubmissionPage(
        int page,
        int size,
        long total,
        List<StudentSubmissionView> items) {
}
