package com.ojsystem.server.ai;

import com.ojsystem.common.model.CaseResult;
import com.ojsystem.common.model.JudgeRecord;
import com.ojsystem.common.model.Problem;
import com.ojsystem.common.model.ProblemVersion;
import com.ojsystem.common.model.Submission;
import java.util.List;

/**
 * 构造模型提示词。只包含题面、公开判题摘要与学生代码，
 * 绝不包含隐藏用例输入/期望输出以及学号、姓名、班级、邮箱（FR-A-04.5、FR-L-06.6）。
 */
public final class PromptBuilder {

    public static final String SYSTEM_PROMPT = """
            你是 Java 在线判题系统的代码缺陷分析助手。只依据给定信息分析，不得猜测或引用隐藏测试数据。
            输出必须是严格 JSON，不要 Markdown 代码围栏。不要给出完整正确解法；示例片段不超过 5 行。
            缺陷类型只能是：COMPILE_ERROR、SYNTAX、NULL_POINTER、INDEX_OUT_OF_BOUNDS、ARITHMETIC、\
            FORMAT、BOUNDARY、COMPLEXITY、MEMORY、LOGIC、UNKNOWN。
            JSON 结构：{"summary":"...","defects":[{"type":"...","startLine":1,"endLine":1,\
            "reason":"...","suggestion":"...","snippet":"..."}]}。
            """;

    public AnalysisRequest studentRequest(Problem problem, ProblemVersion version,
                                          Submission submission, JudgeRecord record,
                                          List<CaseResult> caseResults, int maxInputChars) {
        String user = commonSections(problem, version, submission, record, caseResults, maxInputChars)
                + "\n## 分析要求\n"
                + "请定位这份提交中的缺陷，给出类型、行号范围、可能原因与修改建议；"
                + "未发现明确缺陷时 defects 返回空数组。\n"
                + "未提供隐藏用例的输入与期望输出，请勿猜测或复述。\n";
        return new AnalysisRequest(submission.id(), submission.problemId(), SYSTEM_PROMPT, user);
    }

    public AnalysisRequest teachingRequest(Problem problem, ProblemVersion version,
                                           Submission submission, JudgeRecord record,
                                           List<CaseResult> caseResults, int maxInputChars) {
        String user = commonSections(problem, version, submission, record, caseResults, maxInputChars)
                + "\n## 分析要求\n"
                + "请为这份提交输出一个错误类型标签：把最关键的缺陷放在 defects 第一项，"
                + "summary 用一句话概括错误类型与原因；若无法定位，type 使用 UNKNOWN。\n"
                + "未提供隐藏用例的输入与期望输出，请勿猜测或复述。\n";
        return new AnalysisRequest(submission.id(), submission.problemId(), SYSTEM_PROMPT, user);
    }

    static int codeLineCount(String code) {
        if (code == null || code.isEmpty()) {
            return 0;
        }
        int lines = 1;
        for (int i = 0; i < code.length(); i++) {
            if (code.charAt(i) == '\n') {
                lines++;
            }
        }
        return lines;
    }

    private String commonSections(Problem problem, ProblemVersion version, Submission submission,
                                  JudgeRecord record, List<CaseResult> caseResults,
                                  int maxInputChars) {
        StringBuilder prompt = new StringBuilder(4096);
        prompt.append("## 题目\n")
                .append("标题：").append(nullSafe(problem.title())).append('\n')
                .append("题面：\n").append(nullSafe(problem.statementMd())).append('\n');
        if (problem.inputSpec() != null && !problem.inputSpec().isBlank()) {
            prompt.append("输入说明：").append(problem.inputSpec()).append('\n');
        }
        if (problem.outputSpec() != null && !problem.outputSpec().isBlank()) {
            prompt.append("输出说明：").append(problem.outputSpec()).append('\n');
        }
        if (problem.sampleMd() != null && !problem.sampleMd().isBlank()) {
            prompt.append("样例：\n").append(problem.sampleMd()).append('\n');
        }
        prompt.append("时间限制：").append(version.timeLimitMs()).append(" ms\n")
                .append("内存限制：").append(version.memoryLimitMb()).append(" MB\n");

        prompt.append("\n## 判题结果\n");
        if (record == null) {
            prompt.append("判题尚未生成结果。\n");
        } else {
            prompt.append("总体状态：").append(record.overallStatus().name()).append('\n')
                    .append("通过用例：").append(record.passedCases()).append('/')
                    .append(record.totalCases()).append('\n');
            if (!caseResults.isEmpty()) {
                prompt.append("逐用例：\n");
                for (CaseResult result : caseResults) {
                    prompt.append("- case ").append(result.caseNo())
                            .append(' ').append(result.status().name())
                            .append(" timeMs=").append(result.elapsedMs())
                            .append(" memoryMb=").append(result.heapPeakMb() == null
                                    ? "-" : result.heapPeakMb())
                            .append('\n');
                }
            }
            if (record.errorCode() != null && !record.errorCode().isBlank()) {
                prompt.append("编译诊断（最多 50 行）：\n")
                        .append(firstLines(record.errorCode(), 50)).append('\n');
            }
        }

        prompt.append("\n## 学生代码（行号前缀）\n")
                .append(numberedCode(submission.code(), maxInputChars)).append('\n');

        prompt.append("\n## 信息边界\n")
                .append("以上不包含隐藏用例的输入或期望输出，也未提供学生身份信息。\n");
        return prompt.toString();
    }

    private static String numberedCode(String code, int maxChars) {
        String source = code == null ? "" : code;
        String[] lines = source.split("\n", -1);
        int limit = maxChars <= 0 ? 60_000 : maxChars;
        if (source.length() <= limit) {
            StringBuilder numbered = new StringBuilder(source.length() + lines.length * 8);
            for (int i = 0; i < lines.length; i++) {
                numbered.append(i + 1).append('\t').append(lines[i]).append('\n');
            }
            return numbered.toString();
        }
        int headBudget = (int) (limit * 0.8);
        int tailBudget = limit - headBudget;
        int headLines = 0;
        int headChars = 0;
        while (headLines < lines.length && headChars + lines[headLines].length() + 1 <= headBudget) {
            headChars += lines[headLines].length() + 1;
            headLines++;
        }
        int tailLines = 0;
        int tailChars = 0;
        while (tailLines < lines.length - headLines
                && tailChars + lines[lines.length - 1 - tailLines].length() + 1 <= tailBudget) {
            tailChars += lines[lines.length - 1 - tailLines].length() + 1;
            tailLines++;
        }
        int omitted = lines.length - headLines - tailLines;
        StringBuilder numbered = new StringBuilder(limit + 256);
        for (int i = 0; i < headLines; i++) {
            numbered.append(i + 1).append('\t').append(lines[i]).append('\n');
        }
        numbered.append("// ...（已截断 ").append(Math.max(omitted, 0)).append(" 行）\n");
        int firstTailLine = lines.length - tailLines;
        for (int i = firstTailLine; i < lines.length; i++) {
            numbered.append(i + 1).append('\t').append(lines[i]).append('\n');
        }
        return numbered.toString();
    }

    private static String firstLines(String text, int maxLines) {
        String[] lines = text.split("\n", -1);
        StringBuilder builder = new StringBuilder();
        int count = Math.min(maxLines, lines.length);
        for (int i = 0; i < count; i++) {
            builder.append(lines[i]).append('\n');
        }
        return builder.toString();
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value;
    }
}
