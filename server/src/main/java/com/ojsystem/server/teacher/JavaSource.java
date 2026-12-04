package com.ojsystem.server.teacher;

import com.ojsystem.common.api.ErrorCode;
import com.ojsystem.server.http.ApiException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Java 源码的轻量规则：package 检查与入口类识别（R-02）。
 *
 * <p>不强制 {@code public class Main}，只要求存在 {@code public static void main}，
 * 并按“文件名同名类优先、唯一入口次之”的规则选择入口。</p>
 */
public final class JavaSource {

    private static final Pattern PACKAGE_DECLARATION =
            Pattern.compile("(?m)^\\s*package\\s+[\\w.]+\\s*;");
    private static final Pattern CLASS_DECLARATION =
            Pattern.compile("\\bclass\\s+([A-Za-z_$][\\w$]*)");
    private static final Pattern MAIN_METHOD = Pattern.compile(
            "public\\s+static\\s+void\\s+main\\s*\\(\\s*String\\s*(\\[\\s*\\]|\\.\\.\\.)\\s*\\w+\\s*\\)");

    public static boolean hasPackage(String source) {
        return source != null && PACKAGE_DECLARATION.matcher(stripComments(source)).find();
    }

    public static boolean hasMain(String source) {
        return source != null && MAIN_METHOD.matcher(stripComments(source)).find();
    }

    /**
     * 识别唯一入口类。
     *
     * @throws ApiException {@code SCRIPT_VALIDATION_FAILED}：没有 main 或多个候选
     */
    public static String mainClass(String fileName, String source) {
        String clean = stripComments(source == null ? "" : source);
        if (!MAIN_METHOD.matcher(clean).find()) {
            throw new ApiException(ErrorCode.SCRIPT_VALIDATION_FAILED,
                    fileName + ": 未找到 public static void main(String[]) 方法");
        }
        Matcher matcher = CLASS_DECLARATION.matcher(clean);
        List<ClassRange> classes = new ArrayList<>();
        List<int[]> starts = new ArrayList<>();
        int[] start = new int[1];
        while (matcher.find()) {
            starts.add(new int[]{matcher.start(), matcher.start(1), matcher.end(1)});
        }
        for (int index = 0; index < starts.size(); index++) {
            int[] item = starts.get(index);
            int end = index + 1 < starts.size() ? starts.get(index + 1)[0] : clean.length();
            String body = clean.substring(item[0], end);
            String name = clean.substring(item[1], item[2]);
            if (MAIN_METHOD.matcher(body).find()) {
                classes.add(new ClassRange(name, item[0], end));
            }
        }
        if (classes.isEmpty()) {
            throw new ApiException(ErrorCode.SCRIPT_VALIDATION_FAILED,
                    fileName + ": 未找到声明 main 的类");
        }
        String fileBase = fileName != null && fileName.endsWith(".java")
                ? fileName.substring(0, fileName.length() - ".java".length()) : fileName;
        for (ClassRange range : classes) {
            if (range.name().equals(fileBase)) {
                return range.name();
            }
        }
        if (classes.size() == 1) {
            return classes.get(0).name();
        }
        throw new ApiException(ErrorCode.SCRIPT_VALIDATION_FAILED,
                fileName + ": 无法识别唯一入口类（多个类声明了 main）");
    }

    /** 去掉行注释与块注释；足够用于入口识别，不处理字符串中的 //。 */
    private static String stripComments(String source) {
        return source.replaceAll("(?s)/\\*.*?\\*/", " ").replaceAll("(?m)//.*$", "");
    }

    private record ClassRange(String name, int start, int end) {
    }

    private JavaSource() {
    }
}
