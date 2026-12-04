package com.ojsystem.client.ui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** 题面 Markdown 安全渲染：原始 HTML 转义、表格与代码块可用、链接不保留 href。 */
class MarkdownViewTest {

    @Test
    void escapesRawHtmlAndScripts() {
        String html = MarkdownView.renderHtml("# 标题\n\n<script>alert(1)</script>");
        assertFalse(html.contains("<script>"));
        assertTrue(html.contains("&lt;script&gt;"));
        assertTrue(html.contains("Content-Security-Policy"));
        assertTrue(html.contains("default-src 'none'"));
    }

    @Test
    void rendersTablesAndCodeBlocks() {
        String markdown = "| 名称 | 值 |\n| --- | --- |\n| a | 1 |\n\n```java\nint x = 1;\n```";
        String html = MarkdownView.renderHtml(markdown);
        assertTrue(html.contains("<table>"));
        assertTrue(html.contains("<th>名称</th>"));
        assertTrue(html.contains("<pre><code class=\"language-java\">"));
    }

    @Test
    void stripsLinkTargetsAndImageSources() {
        String html = MarkdownView.renderHtml(
                "[站点](https://example.com)\n\n![图](https://example.com/a.png)");
        assertFalse(html.contains("<a href="));
        assertFalse(html.contains("<img src="));
        assertTrue(html.contains("data-href"));
        assertTrue(html.contains("data-src"));
    }
}
