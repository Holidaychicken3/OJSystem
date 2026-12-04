package com.ojsystem.client.ui;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 题面与样例文本处理。
 *
 * <p>样例使用约定格式存储：
 * <pre>
 * 【输入样例】
 * ...
 * 【输出样例】
 * ...
 * </pre>
 * 旧数据没有标记时按“输入/输出”行首降级拆分。</p>
 */
public final class ProblemStatement {

    private static final String IN_MARK = "【输入样例】";
    private static final String OUT_MARK = "【输出样例】";

    private static final Pattern SCRIPT = Pattern.compile("(?is)<script\\b[^>]*>.*?</script>");
    private static final Pattern STYLE = Pattern.compile("(?is)<style\\b[^>]*>.*?</style>");
    private static final Pattern HTML_TAG = Pattern.compile("<[^>]+>");
    private static final Pattern CODE_BLOCK = Pattern.compile("(?s)```[^\\n]*\\n.*?```");
    private static final Pattern SAMPLE_HEADING = Pattern.compile(
            "(?i)^\\s*#{0,6}\\s*(输入输出样例|输入输出示例|输入样例|输出样例|样例|示例代码|参考代码|参考答案)"
                    + "(\\s|：|:|$).*$");
    private static final Pattern IN_HEADING = Pattern.compile(
            "(?i)^\\s*#{0,6}\\s*(输入样例|输入|输入数据)\\s*[:：]?\\s*$");
    private static final Pattern OUT_HEADING = Pattern.compile(
            "(?i)^\\s*#{0,6}\\s*(输出样例|输出|输出数据)\\s*[:：]?\\s*$");
    private static final Pattern SCALE_HEADING = Pattern.compile(
            "(?i)^\\s*#{1,6}\\s*数据规模\\s*$");

    private ProblemStatement() {
    }

    /** 学生端展示前清洗题材：去掉脚本、HTML 标签、答案代码块与重复样例章节。 */
    public static String cleanForDisplay(String markdown) {
        if (markdown == null) {
            return "";
        }
        String text = SCRIPT.matcher(markdown).replaceAll("");
        text = STYLE.matcher(text).replaceAll("");
        text = HTML_TAG.matcher(text).replaceAll("");
        text = removeAnswerCode(text);
        text = truncateAtSample(text);
        text = removeSampleTables(text);
        return text.stripTrailing();
    }

    /** 移除没有标题、直接嵌在题面里的“输入/输出”示例表格。 */
    private static String removeSampleTables(String text) {
        String[] lines = text.split("\\R", -1);
        StringBuilder builder = new StringBuilder();
        boolean skipping = false;
        for (String line : lines) {
            String trimmed = line.trim();
            if (!skipping && trimmed.startsWith("|")
                    && trimmed.contains("输入") && trimmed.contains("输出")) {
                skipping = true;
                continue;
            }
            if (skipping) {
                if (trimmed.startsWith("|")) {
                    continue;
                }
                skipping = false;
            }
            builder.append(line).append('\n');
        }
        return builder.toString();
    }

    private static String removeAnswerCode(String text) {
        Matcher matcher = CODE_BLOCK.matcher(text);
        StringBuilder builder = new StringBuilder();
        int last = 0;
        while (matcher.find()) {
            String block = matcher.group();
            if (block.contains("System.out.print")) {
                builder.append(text, last, matcher.start());
                last = matcher.end();
            }
        }
        builder.append(text.substring(last));
        return builder.toString();
    }

    private static String truncateAtSample(String text) {
        String[] lines = text.split("\\R", -1);
        StringBuilder builder = new StringBuilder();
        for (String line : lines) {
            if (SAMPLE_HEADING.matcher(line).matches()) {
                break;
            }
            builder.append(line).append('\n');
        }
        return builder.toString();
    }

    /** 拆出输入样例与输出样例。 */
    public static SampleSections parse(String sampleMd) {
        if (sampleMd == null || sampleMd.isBlank()) {
            return new SampleSections("", "");
        }
        String text = sampleMd.replace("\r\n", "\n").replace('\r', '\n');
        int inIndex = text.indexOf(IN_MARK);
        int outIndex = text.indexOf(OUT_MARK);
        if (inIndex >= 0 || outIndex >= 0) {
            String input = "";
            String output = "";
            if (inIndex >= 0) {
                int start = inIndex + IN_MARK.length();
                int end = outIndex > start ? outIndex : text.length();
                input = text.substring(start, end).trim();
            }
            if (outIndex >= 0) {
                output = text.substring(outIndex + OUT_MARK.length()).trim();
            }
            return new SampleSections(input, output);
        }
        return parseByHeadings(text);
    }

    private static SampleSections parseByHeadings(String text) {
        SampleSections table = parseTable(text);
        if (table != null) {
            return table;
        }
        String[] lines = text.split("\n", -1);
        int inLine = -1;
        int outLine = -1;
        for (int i = 0; i < lines.length; i++) {
            if (inLine < 0 && IN_HEADING.matcher(lines[i]).matches()) {
                inLine = i;
            } else if (OUT_HEADING.matcher(lines[i]).matches()) {
                outLine = i;
                break;
            }
        }
        if (inLine < 0 && outLine < 0) {
            return new SampleSections(text.trim(), "");
        }
        String input = "";
        String output = "";
        if (inLine >= 0) {
            int end = outLine > inLine ? outLine : lines.length;
            input = joinLines(lines, inLine + 1, end);
        }
        if (outLine >= 0) {
            output = joinLines(lines, outLine + 1, lines.length);
        }
        return new SampleSections(input, output);
    }

    /** 识别 Markdown 表格：| 输入 | 输出 |。 */
    private static SampleSections parseTable(String text) {
        String[] lines = text.split("\n", -1);
        for (int i = 0; i + 2 < lines.length; i++) {
            String header = lines[i].trim();
            if (!header.startsWith("|") || !lines[i + 1].contains("---")) {
                continue;
            }
            String[] headers = cells(header);
            int inIndex = -1;
            int outIndex = -1;
            for (int c = 0; c < headers.length; c++) {
                if (headers[c].contains("输入")) {
                    inIndex = c;
                } else if (headers[c].contains("输出")) {
                    outIndex = c;
                }
            }
            if (inIndex < 0 || outIndex < 0) {
                continue;
            }
            String[] values = cells(lines[i + 2].trim());
            if (inIndex >= values.length || outIndex >= values.length) {
                continue;
            }
            return new SampleSections(values[inIndex].trim(), values[outIndex].trim());
        }
        return null;
    }

    private static String[] cells(String line) {
        String trimmed = line.trim();
        if (trimmed.startsWith("|")) {
            trimmed = trimmed.substring(1);
        }
        if (trimmed.endsWith("|")) {
            trimmed = trimmed.substring(0, trimmed.length() - 1);
        }
        return trimmed.split("\\|", -1);
    }

    private static String joinLines(String[] lines, int from, int to) {
        StringBuilder builder = new StringBuilder();
        for (int i = from; i < to; i++) {
            if (builder.length() > 0) {
                builder.append('\n');
            }
            builder.append(lines[i]);
        }
        return builder.toString().trim();
    }

    /** 合并输入样例与输出样例为存储格式。 */
    public static String join(String input, String output) {
        StringBuilder builder = new StringBuilder();
        if (input != null && !input.isBlank()) {
            builder.append(IN_MARK).append('\n').append(input.stripTrailing());
        }
        if (output != null && !output.isBlank()) {
            if (builder.length() > 0) {
                builder.append("\n\n");
            }
            builder.append(OUT_MARK).append('\n').append(output.stripTrailing());
        }
        return builder.toString();
    }

    /** 从题面中提取“数据规模”章节。 */
    public static String extractDataScale(String statement) {
        if (statement == null) {
            return "";
        }
        String[] lines = statement.replace("\r\n", "\n").split("\n", -1);
        int start = -1;
        for (int i = 0; i < lines.length; i++) {
            if (SCALE_HEADING.matcher(lines[i]).matches()) {
                start = i + 1;
                break;
            }
        }
        if (start < 0) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        for (int i = start; i < lines.length; i++) {
            if (lines[i].matches("^#{1,6}\\s+.*$")) {
                break;
            }
            builder.append(lines[i]).append('\n');
        }
        return builder.toString().trim();
    }

    /** 移除题面中的“数据规模”章节。 */
    public static String removeDataScale(String statement) {
        if (statement == null) {
            return "";
        }
        String[] lines = statement.replace("\r\n", "\n").split("\n", -1);
        int start = -1;
        for (int i = 0; i < lines.length; i++) {
            if (SCALE_HEADING.matcher(lines[i]).matches()) {
                start = i;
                break;
            }
        }
        if (start < 0) {
            return statement.stripTrailing();
        }
        int end = lines.length;
        for (int i = start + 1; i < lines.length; i++) {
            if (lines[i].matches("^#{1,6}\\s+.*$")) {
                end = i;
                break;
            }
        }
        StringBuilder builder = new StringBuilder();
        for (int i = 0; i < start; i++) {
            builder.append(lines[i]).append('\n');
        }
        for (int i = end; i < lines.length; i++) {
            builder.append(lines[i]).append('\n');
        }
        return builder.toString().trim();
    }

    /** 把“数据规模”追加到题面末尾。 */
    public static String withDataScale(String statement, String dataScale) {
        String base = removeDataScale(statement);
        if (dataScale == null || dataScale.isBlank()) {
            return base;
        }
        if (base.isEmpty()) {
            return "## 数据规模\n" + dataScale.stripTrailing();
        }
        return base + "\n\n## 数据规模\n" + dataScale.stripTrailing();
    }

    /** 输入/输出样例。 */
    public record SampleSections(String input, String output) {
    }
}
