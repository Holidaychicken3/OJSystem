package com.ojsystem.common.api;

import java.util.List;

/** 教师提交记录分页结果，固定每页 20 条。 */
public record TeacherSubmissionPage(int page, int size, long total,
                                    List<TeacherSubmissionView> items) {
}
