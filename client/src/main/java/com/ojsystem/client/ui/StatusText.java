package com.ojsystem.client.ui;

import java.util.Locale;
import java.util.Set;

/** 判题状态与本人状态的中文文案、颜色与图标（颜色 + 图标 + 文字三重表达）。 */
public final class StatusText {

    private static final Set<String> JUDGING =
            Set.of("CREATED", "QUEUED", "COMPILING", "RUNNING", "JUDGING");

    public static final Set<String> TERMINAL = Set.of(
            "ACCEPTED", "WRONG_ANSWER", "TIME_LIMIT_EXCEEDED", "MEMORY_LIMIT_EXCEEDED",
            "RUNTIME_ERROR", "COMPILE_ERROR", "SYSTEM_ERROR");

    private static final Set<String> FAILURES = Set.of(
            "WRONG_ANSWER", "TIME_LIMIT_EXCEEDED", "MEMORY_LIMIT_EXCEEDED",
            "RUNTIME_ERROR", "COMPILE_ERROR");

    private StatusText() {
    }

    public static boolean isJudging(String status) {
        return status != null && JUDGING.contains(status);
    }

    public static boolean isTerminal(String status) {
        return status != null && TERMINAL.contains(status);
    }

    public static boolean supportsAiEntry(String status) {
        return status != null && FAILURES.contains(status);
    }

    public static String text(String status) {
        if (status == null) {
            return "未知";
        }
        return switch (status.toUpperCase(Locale.ROOT)) {
            case "CREATED" -> "已创建";
            case "QUEUED" -> "排队中";
            case "COMPILING", "RUNNING", "JUDGING" -> "判题中";
            case "ACCEPTED" -> "通过";
            case "WRONG_ANSWER" -> "答案错误";
            case "TIME_LIMIT_EXCEEDED" -> "运行超时";
            case "MEMORY_LIMIT_EXCEEDED" -> "内存超限";
            case "RUNTIME_ERROR" -> "运行错误";
            case "COMPILE_ERROR" -> "编译错误";
            case "SYSTEM_ERROR" -> "系统错误";
            case "PASSED" -> "通过";
            case "FAILED" -> "未通过";
            case "NOT_STARTED" -> "未开始";
            case "ATTEMPTED" -> "尝试过";
            case "SOLVED" -> "已通过";
            case "DRAFT" -> "草稿";
            case "CHECKED" -> "已校验";
            case "PUBLISHED" -> "已发布";
            case "GENERATED" -> "程序生成";
            case "IMPORTED" -> "导入数据";
            default -> status;
        };
    }

    public static String color(String status) {
        if (status == null) {
            return Theme.TEXT_MUTED;
        }
        return switch (status.toUpperCase(Locale.ROOT)) {
            case "ACCEPTED", "SOLVED" -> Theme.SUCCESS;
            case "WRONG_ANSWER" -> Theme.DANGER;
            case "TIME_LIMIT_EXCEEDED" -> Theme.WARNING;
            case "MEMORY_LIMIT_EXCEEDED" -> "#7C3AED";
            case "RUNTIME_ERROR" -> "#EA580C";
            case "COMPILE_ERROR" -> "#64748B";
            case "SYSTEM_ERROR" -> "#B91C1C";
            case "CREATED", "QUEUED", "COMPILING", "RUNNING", "JUDGING" -> Theme.INFO;
            case "ATTEMPTED" -> Theme.INFO;
            case "NOT_STARTED" -> Theme.TEXT_MUTED;
            default -> Theme.TEXT_SECONDARY;
        };
    }

    /** 图标名，供 {@link StatusBadge} 映射为 Feather 图标；空串表示不显示图标。 */
    public static String icon(String status) {
        if (status == null) {
            return "";
        }
        return switch (status.toUpperCase(Locale.ROOT)) {
            case "ACCEPTED", "SOLVED" -> "check";
            case "WRONG_ANSWER" -> "x";
            case "TIME_LIMIT_EXCEEDED" -> "clock";
            case "MEMORY_LIMIT_EXCEEDED" -> "cpu";
            case "RUNTIME_ERROR" -> "alert-triangle";
            case "COMPILE_ERROR" -> "code";
            case "SYSTEM_ERROR" -> "server";
            case "CREATED", "QUEUED", "COMPILING", "RUNNING", "JUDGING" -> "loader";
            default -> "";
        };
    }
}
