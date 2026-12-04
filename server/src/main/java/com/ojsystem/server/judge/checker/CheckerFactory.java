package com.ojsystem.server.judge.checker;

import com.ojsystem.server.judge.sandbox.Sandbox;

/** 按 problem_version.checker_source 选择校验器。 */
public final class CheckerFactory {

    private CheckerFactory() {
    }

    public static Checker create(String checkerSource, Sandbox sandbox) {
        if (checkerSource == null || checkerSource.isBlank()
                || "builtin:exact".equalsIgnoreCase(checkerSource.trim())) {
            return new ExactChecker();
        }
        String trimmed = checkerSource.trim();
        if (trimmed.regionMatches(true, 0, "builtin:float:", 0, "builtin:float:".length())) {
            String raw = trimmed.substring("builtin:float:".length()).trim();
            try {
                return new FloatToleranceChecker(Double.parseDouble(raw));
            } catch (NumberFormatException e) {
                return new FloatToleranceChecker(1e-6);
            }
        }
        return new ProcessChecker(sandbox, checkerSource);
    }
}
