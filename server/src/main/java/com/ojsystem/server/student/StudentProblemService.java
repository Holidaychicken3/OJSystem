package com.ojsystem.server.student;

import com.ojsystem.common.api.ErrorCode;
import com.ojsystem.common.api.StudentProblemDetail;
import com.ojsystem.common.api.StudentProblemView;
import com.ojsystem.server.http.ApiException;
import java.util.List;
import java.util.Locale;

/** 学生题目列表与详情服务（FR-S-02、FR-S-03）。 */
public final class StudentProblemService {

    private final StudentProblemDao dao;

    public StudentProblemService(StudentProblemDao dao) {
        this.dao = dao;
    }

    public List<StudentProblemView> list(long studentId, String knowledge, String difficulty,
                                         String status) {
        String myStatus = normalizeStatus(status);
        return dao.listPublished(studentId, knowledge, difficulty).stream()
                .filter(item -> myStatus == null || myStatus.equals(item.myStatus()))
                .toList();
    }

    public StudentProblemDetail detail(long problemId) {
        return dao.findDetail(problemId)
                .orElseThrow(() -> new ApiException(ErrorCode.PROBLEM_NOT_FOUND));
    }

    private static String normalizeStatus(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        String value = status.trim().toUpperCase(Locale.ROOT);
        return switch (value) {
            case "NOT_STARTED", "ATTEMPTED", "SOLVED" -> value;
            default -> throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST,
                    "status 仅支持 NOT_STARTED、ATTEMPTED、SOLVED");
        };
    }
}
