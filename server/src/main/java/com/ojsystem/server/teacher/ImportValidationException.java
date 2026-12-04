package com.ojsystem.server.teacher;

import java.util.List;
import java.util.stream.Collectors;

/** 导入文件校验失败，携带逐文件问题。 */
public final class ImportValidationException extends RuntimeException {

    private final List<Issue> issues;

    public ImportValidationException(List<Issue> issues) {
        super(issues.stream().limit(10)
                .map(issue -> "[" + issue.code() + "] " + issue.message())
                .collect(Collectors.joining("\n")));
        this.issues = List.copyOf(issues);
    }

    public List<Issue> issues() {
        return issues;
    }

    /**
     * @param fileName 相关文件名；批量问题可为 null
     * @param code     NAME_INVALID / EMPTY_FILE / ENCODING_INVALID / TOO_LARGE /
     *                 MISSING_PAIR / EXTRA_FILE / TOO_MANY_CASES / NO_CASES
     */
    public record Issue(String fileName, String code, String message) {
    }
}
