package com.ojsystem.server.teacher;

import com.ojsystem.common.model.JudgeStatus;
import java.util.List;

/**
 * 单条提交的纯规则错误分类（FR-L-01）。
 *
 * <p>分类只依赖提交状态、最新判题记录的通过数与逐用例原因码，是纯函数：
 * 相同输入必然得到相同输出（幂等），规则或阈值变化时提升 {@link #RULE_VERSION}。</p>
 */
public final class ErrorClassifier {

    /** 规则表版本，随分类结果一起返回（FR-L-01.9）。 */
    public static final String RULE_VERSION = "1";

    public static final String COMPILE_ERROR = "COMPILE_ERROR";
    public static final String NULL_POINTER = "NULL_POINTER";
    public static final String INDEX_OUT_OF_BOUNDS = "INDEX_OUT_OF_BOUNDS";
    public static final String ARITHMETIC = "ARITHMETIC";
    public static final String RUNTIME_OTHER = "RUNTIME_OTHER";
    public static final String PARTIAL_FAIL = "PARTIAL_FAIL";
    public static final String MASS_FAIL = "MASS_FAIL";
    public static final String TIMEOUT = "TIMEOUT";
    public static final String MEMORY = "MEMORY";
    public static final String UNKNOWN = "UNKNOWN";

    /** WRONG_ANSWER 按通过率分档的阈值（FR-L-01.3/01.4）。 */
    private static final double PARTIAL_FAIL_THRESHOLD = 0.6;

    /**
     * 对一条提交做唯一分类。
     *
     * @param status      提交最终状态；null 或非失败状态返回 {@link #UNKNOWN}
     * @param passedCases 最新判题记录的通过用例数，缺失时为 null
     * @param totalCases  最新判题记录的用例总数，缺失时为 null
     * @param reasonCodes 最新判题记录的逐用例原因码，可为空
     */
    public static String classify(JudgeStatus status, Integer passedCases, Integer totalCases,
                                  List<String> reasonCodes) {
        if (status == null) {
            return UNKNOWN;
        }
        return switch (status) {
            case COMPILE_ERROR -> COMPILE_ERROR;
            case TIME_LIMIT_EXCEEDED -> TIMEOUT;
            case MEMORY_LIMIT_EXCEEDED -> MEMORY;
            case RUNTIME_ERROR -> recordMissing(passedCases, totalCases)
                    ? UNKNOWN : classifyRuntime(reasonCodes);
            case WRONG_ANSWER -> recordMissing(passedCases, totalCases)
                    ? UNKNOWN : classifyWrongAnswer(passedCases, totalCases);
            case SYSTEM_ERROR -> UNKNOWN;
            default -> UNKNOWN;
        };
    }

    private static boolean recordMissing(Integer passedCases, Integer totalCases) {
        return totalCases == null || totalCases <= 0 || passedCases == null;
    }

    private static String classifyWrongAnswer(int passedCases, int totalCases) {
        double rate = (double) passedCases / totalCases;
        return rate >= PARTIAL_FAIL_THRESHOLD ? PARTIAL_FAIL : MASS_FAIL;
    }

    private static String classifyRuntime(List<String> reasonCodes) {
        boolean nullPointer = false;
        boolean indexOutOfBounds = false;
        boolean arithmetic = false;
        if (reasonCodes != null) {
            for (String raw : reasonCodes) {
                if (raw == null) {
                    continue;
                }
                switch (raw.trim()) {
                    case NULL_POINTER -> nullPointer = true;
                    case INDEX_OUT_OF_BOUNDS -> indexOutOfBounds = true;
                    case ARITHMETIC -> arithmetic = true;
                    default -> {
                        // NON_ZERO_EXIT 或其他原因码归入 RUNTIME_OTHER
                    }
                }
            }
        }
        if (nullPointer) {
            return NULL_POINTER;
        }
        if (indexOutOfBounds) {
            return INDEX_OUT_OF_BOUNDS;
        }
        if (arithmetic) {
            return ARITHMETIC;
        }
        return RUNTIME_OTHER;
    }

    private ErrorClassifier() {
    }
}
