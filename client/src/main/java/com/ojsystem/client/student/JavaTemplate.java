package com.ojsystem.client.student;

/** 作答模板：合法 Java 骨架，不依赖题目字段。 */
public final class JavaTemplate {

    public static final String TEMPLATE = """
            import java.util.*;

            public class Main {
                public static void main(String[] args) {
                    Scanner scanner = new Scanner(System.in);
                    // TODO: 在此实现
                }
            }
            """;

    private JavaTemplate() {
    }

    /** 在光标处插入模板；已有代码保留。 */
    public static String insert(String current, int caret, String template) {
        String source = current == null ? "" : current;
        int index = Math.max(0, Math.min(caret, source.length()));
        return source.substring(0, index) + template + source.substring(index);
    }
}
