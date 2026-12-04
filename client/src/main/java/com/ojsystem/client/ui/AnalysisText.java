package com.ojsystem.client.ui;

/** AI 分析文案映射：缺陷类型、任务状态、批次状态与失败提示。 */
public final class AnalysisText {

    public static String type(String raw) {
        if (raw == null) {
            return "未知";
        }
        return switch (raw) {
            case "COMPILE_ERROR" -> "编译错误";
            case "SYNTAX" -> "语法错误";
            case "NULL_POINTER" -> "空指针";
            case "INDEX_OUT_OF_BOUNDS" -> "下标越界";
            case "ARITHMETIC" -> "算术错误";
            case "FORMAT" -> "格式错误";
            case "BOUNDARY" -> "边界条件";
            case "COMPLEXITY" -> "复杂度问题";
            case "MEMORY" -> "内存问题";
            case "LOGIC" -> "逻辑错误";
            default -> "未知";
        };
    }

    public static String status(String raw) {
        if (raw == null) {
            return "未知";
        }
        return switch (raw) {
            case "PENDING" -> "排队中";
            case "RUNNING" -> "分析中";
            case "SUCCEEDED" -> "已完成";
            case "FAILED" -> "失败";
            case "TIMEOUT" -> "超时";
            default -> raw;
        };
    }

    public static String batchStatus(String raw) {
        if (raw == null) {
            return "未知";
        }
        return switch (raw) {
            case "EMPTY" -> "暂无需要分析的提交";
            case "RUNNING" -> "分析中";
            case "SUCCEEDED" -> "全部完成";
            case "PARTIAL" -> "部分完成";
            case "FAILED" -> "分析失败";
            default -> raw;
        };
    }

    public static String failure(String errorCode) {
        if (errorCode == null) {
            return "AI 分析暂不可用，可稍后重试";
        }
        return switch (errorCode) {
            case "AI_TIMEOUT" -> "分析超时，可稍后重试";
            case "OUTPUT_LEAK" -> "分析结果未通过安全检查，请稍后重试";
            case "AI_NOT_CONFIGURED", "AI_DISABLED" -> "AI 分析暂不可用，可稍后重试";
            default -> "AI 分析暂不可用，可稍后重试";
        };
    }

    private AnalysisText() {
    }
}
