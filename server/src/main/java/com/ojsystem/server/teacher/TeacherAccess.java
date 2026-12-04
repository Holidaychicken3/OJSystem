package com.ojsystem.server.teacher;

import com.ojsystem.common.api.ErrorCode;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.VersionStatus;
import com.ojsystem.server.dao.ProblemDao;
import com.ojsystem.server.http.ApiException;

/** 教师题目/版本归属与状态校验。 */
final class TeacherAccess {

    static Problem requireProblem(ProblemDao dao, long teacherId, long problemId) {
        Problem problem = dao.findById(problemId)
                .orElseThrow(() -> new ApiException(ErrorCode.TEACHER_PROBLEM_NOT_FOUND));
        if (problem.createdBy() != teacherId) {
            throw new ApiException(ErrorCode.AUTH_FORBIDDEN);
        }
        return problem;
    }

    static ProblemVersion requireVersion(ProblemDao dao, long teacherId, long versionId) {
        ProblemVersion version = dao.findVersionById(versionId)
                .orElseThrow(() -> new ApiException(ErrorCode.TEACHER_VERSION_NOT_FOUND));
        requireProblem(dao, teacherId, version.problemId());
        return version;
    }

    static void requireDraft(ProblemVersion version) {
        if (version.status() == VersionStatus.PUBLISHED) {
            throw new ApiException(ErrorCode.PROBLEM_PUBLISHED_READONLY);
        }
        if (version.status() != VersionStatus.DRAFT) {
            throw new ApiException(ErrorCode.VERSION_STATE_INVALID);
        }
    }

    private TeacherAccess() {
    }
}
