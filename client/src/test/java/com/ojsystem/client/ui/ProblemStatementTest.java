package com.ojsystem.client.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ProblemStatementTest {

    @Test
    void cleanForDisplayRemovesScriptAnswerCodeAndDuplicateSample() {
        String markdown = "# 两数之和\n\n给定两个整数，求和。\n\n"
                + "<script>alert('x')</script>\n\n"
                + "```java\nSystem.out.println(a + b);\n```\n\n"
                + "## 输入输出样例\n\n| 输入 | 输出 |\n| --- | --- |\n| 1 2 | 3 |";
        String cleaned = ProblemStatement.cleanForDisplay(markdown);
        assertTrue(cleaned.contains("给定两个整数，求和"));
        assertFalse(cleaned.contains("script"));
        assertFalse(cleaned.contains("System.out"));
        assertFalse(cleaned.contains("输入输出样例"));
        assertFalse(cleaned.contains("| 1 2 |"));
    }

    @Test
    void removesEmbeddedSampleTableWithoutHeading() {
        String markdown = "# 两数之和\n\n给定两个整数，求和。\n\n"
                + "| 输入 | 输出 |\n| --- | --- |\n| 1 2 | 3 |\n\n"
                + "## 数据规模\n1≤a≤10^9";
        String cleaned = ProblemStatement.cleanForDisplay(markdown);
        assertTrue(cleaned.contains("给定两个整数，求和"));
        assertFalse(cleaned.contains("| 输入 |"));
        assertFalse(cleaned.contains("| 1 2 |"));
        assertTrue(cleaned.contains("## 数据规模"));
    }

    @Test
    void keepsNormalCodeBlocks() {
        String markdown = "示例：\n\n```java\nint a = 1;\n```\n";
        String cleaned = ProblemStatement.cleanForDisplay(markdown);
        assertTrue(cleaned.contains("int a = 1;"));
    }

    @Test
    void parsesMarkedSamples() {
        ProblemStatement.SampleSections sections = ProblemStatement.parse(
                "【输入样例】\n1 2\n【输出样例】\n3");
        assertEquals("1 2", sections.input());
        assertEquals("3", sections.output());
    }

    @Test
    void parsesLegacyHeadingSamples() {
        ProblemStatement.SampleSections sections = ProblemStatement.parse(
                "输入\n1 2\n输出\n3");
        assertEquals("1 2", sections.input());
        assertEquals("3", sections.output());
    }

    @Test
    void parsesMarkdownTableSamples() {
        ProblemStatement.SampleSections sections = ProblemStatement.parse(
                "| 输入 | 输出 |\n| --- | --- |\n| 1 2 | 3 |");
        assertEquals("1 2", sections.input());
        assertEquals("3", sections.output());
    }

    @Test
    void fallbackPutsWholeSampleIntoInput() {
        ProblemStatement.SampleSections sections = ProblemStatement.parse("1 2 -> 3");
        assertEquals("1 2 -> 3", sections.input());
        assertEquals("", sections.output());
    }

    @Test
    void joinsAndRoundTripsSamples() {
        String joined = ProblemStatement.join("1 2", "3");
        ProblemStatement.SampleSections sections = ProblemStatement.parse(joined);
        assertEquals("1 2", sections.input());
        assertEquals("3", sections.output());
    }

    @Test
    void appendsAndExtractsDataScale() {
        String statement = ProblemStatement.withDataScale("原题面", "1 ≤ n ≤ 10^5");
        assertTrue(statement.contains("## 数据规模"));
        assertEquals("1 ≤ n ≤ 10^5", ProblemStatement.extractDataScale(statement));
        assertEquals("原题面", ProblemStatement.removeDataScale(statement));
    }
}
