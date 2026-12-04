package com.ojsystem.server.student;

import com.ojsystem.common.api.StudentChecklistView;
import com.ojsystem.common.model.JudgeStatus;
import com.ojsystem.server.dao.SubmissionDao;
import com.ojsystem.server.teacher.AnalysisRow;
import com.ojsystem.server.teacher.ErrorClassifier;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 学生自查清单（FR-L-02）。
 *
 * <p>只聚合基础错误分类，按学生本人统计；MASS_FAIL/TIMEOUT/MEMORY/UNKNOWN 不进入清单。</p>
 */
public final class StudentChecklistService {

    /** 进入自查清单的分类及其展示顺序。 */
    private static final List<String> CATEGORIES = List.of(
            ErrorClassifier.COMPILE_ERROR,
            ErrorClassifier.NULL_POINTER,
            ErrorClassifier.INDEX_OUT_OF_BOUNDS,
            ErrorClassifier.ARITHMETIC,
            ErrorClassifier.RUNTIME_OTHER,
            ErrorClassifier.PARTIAL_FAIL);

    private static final Map<String, String> LABELS = Map.of(
            ErrorClassifier.COMPILE_ERROR, "编译错误",
            ErrorClassifier.NULL_POINTER, "空指针",
            ErrorClassifier.INDEX_OUT_OF_BOUNDS, "数组越界",
            ErrorClassifier.ARITHMETIC, "算术异常",
            ErrorClassifier.RUNTIME_OTHER, "其他运行异常",
            ErrorClassifier.PARTIAL_FAIL, "个别用例错误");

    private static final Map<String, String> SUGGESTIONS = Map.of(
            ErrorClassifier.COMPILE_ERROR, "检查语法、括号与变量声明",
            ErrorClassifier.NULL_POINTER, "检查对象是否初始化",
            ErrorClassifier.INDEX_OUT_OF_BOUNDS, "检查数组下标与字符串长度",
            ErrorClassifier.ARITHMETIC, "检查除数是否为 0",
            ErrorClassifier.RUNTIME_OTHER, "检查异常堆栈与边界输入",
            ErrorClassifier.PARTIAL_FAIL, "对照失败用例检查边界与特殊值");

    private final SubmissionDao submissionDao;

    public StudentChecklistService(SubmissionDao submissionDao) {
        this.submissionDao = submissionDao;
    }

    public StudentChecklistView checklist(long studentId) {
        return build(submissionDao.listChecklistRows(studentId), Instant.now());
    }

    static StudentChecklistView build(List<AnalysisRow> rows, Instant generatedAt) {
        Map<String, Accumulator> accumulators = new HashMap<>();
        for (AnalysisRow row : rows) {
            JudgeStatus status = parseStatus(row.status());
            if (status == null || status == JudgeStatus.ACCEPTED) {
                continue;
            }
            String category = ErrorClassifier.classify(status, row.passedCases(),
                    row.totalCases(), row.reasonCodeList());
            if (!CATEGORIES.contains(category)) {
                continue;
            }
            accumulators.computeIfAbsent(category, key -> new Accumulator())
                    .accept(row);
        }
        List<StudentChecklistView.Item> items = new ArrayList<>();
        for (Map.Entry<String, Accumulator> entry : accumulators.entrySet()) {
            Accumulator value = entry.getValue();
            String category = entry.getKey();
            items.add(new StudentChecklistView.Item(category, LABELS.get(category),
                    SUGGESTIONS.get(category), value.count, value.lastSubmissionId,
                    value.lastSubmittedAt));
        }
        items.sort(Comparator.comparingInt(StudentChecklistView.Item::count).reversed()
                .thenComparingInt(item -> CATEGORIES.indexOf(item.category())));
        long generated = generatedAt == null ? System.currentTimeMillis() : generatedAt.toEpochMilli();
        return new StudentChecklistView(generated, items);
    }

    private static JudgeStatus parseStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return JudgeStatus.valueOf(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static final class Accumulator {
        private int count;
        private long lastSubmissionId;
        private long lastSubmittedAt;
        private Instant lastCreatedAt;

        void accept(AnalysisRow row) {
            count++;
            Instant createdAt = row.createdAt();
            boolean later = lastCreatedAt == null
                    || (createdAt != null && (createdAt.isAfter(lastCreatedAt)
                    || (createdAt.equals(lastCreatedAt) && row.submissionId() > lastSubmissionId)));
            if (later) {
                lastCreatedAt = createdAt;
                lastSubmissionId = row.submissionId();
                lastSubmittedAt = createdAt == null ? 0L : createdAt.toEpochMilli();
            }
        }
    }
}
