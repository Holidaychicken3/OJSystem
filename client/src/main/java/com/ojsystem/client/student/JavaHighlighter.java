package com.ojsystem.client.student;

import java.util.Collection;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.fxmisc.richtext.model.StyleSpans;
import org.fxmisc.richtext.model.StyleSpansBuilder;

/** Java 语法高亮：关键字、字符串、注释、数字。 */
final class JavaHighlighter {

    private static final String[] KEYWORDS = {
        "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
        "const", "continue", "default", "do", "double", "else", "enum", "extends", "final",
        "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int",
        "interface", "long", "native", "new", "package", "private", "protected", "public",
        "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this",
        "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false",
        "null", "var", "record", "sealed", "permits", "yield"
    };

    private static final Pattern PATTERN = Pattern.compile(
            "(?<COMMENT>//[^\\n]*|/\\*(?:[^*]|\\*+[^*/])*\\*+/)"
                    + "|(?<STRING>\"(?:[^\"\\\\]|\\\\.)*\"|'(?:[^'\\\\]|\\\\.)*')"
                    + "|(?<KEYWORD>\\b(?:" + String.join("|", KEYWORDS) + ")\\b)"
                    + "|(?<NUMBER>\\b\\d+(?:\\.\\d+)?\\b)");

    private JavaHighlighter() {
    }

    static StyleSpans<Collection<String>> compute(String text) {
        String source = text == null ? "" : text;
        StyleSpansBuilder<Collection<String>> builder = new StyleSpansBuilder<>();
        Matcher matcher = PATTERN.matcher(source);
        int last = 0;
        while (matcher.find()) {
            String style = matcher.group("COMMENT") != null ? "java-comment"
                    : matcher.group("STRING") != null ? "java-string"
                    : matcher.group("KEYWORD") != null ? "java-keyword"
                    : "java-number";
            builder.add(List.of(), matcher.start() - last);
            builder.add(List.of(style), matcher.end() - matcher.start());
            last = matcher.end();
        }
        builder.add(List.of(), source.length() - last);
        return builder.create();
    }
}
