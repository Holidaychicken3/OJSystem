package com.ojsystem.client.ui;

import java.util.List;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.concurrent.Worker;
import javafx.scene.layout.StackPane;
import javafx.scene.web.WebEngine;
import javafx.scene.web.WebView;
import javafx.util.Duration;
import org.commonmark.Extension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;

/**
 * 题面 Markdown 渲染。
 *
 * <p>CommonMark 默认转义原始 HTML；渲染结果注入 CSP，禁止脚本与外部资源；
 * 同时移除链接的 href，避免点击后跳出客户端。颜色跟随当前主题。</p>
 */
public final class MarkdownView extends StackPane {

    private static final List<Extension> EXTENSIONS = List.of(TablesExtension.create());
    private static final Parser PARSER = Parser.builder().extensions(EXTENSIONS).build();
    private static final HtmlRenderer RENDERER = HtmlRenderer.builder()
            .extensions(EXTENSIONS)
            .escapeHtml(true)
            .build();

    private final WebView webView = new WebView();
    private final WebEngine engine = webView.getEngine();
    private final PauseTransition resizeDebounce = new PauseTransition(Duration.millis(120));
    private boolean loaded;

    public MarkdownView() {
        webView.setContextMenuEnabled(false);
        webView.setMinHeight(0);
        webView.setPrefHeight(40);
        engine.setJavaScriptEnabled(true);
        getChildren().add(webView);
        setMinHeight(40);
        setPrefHeight(40);
        engine.getLoadWorker().stateProperty().addListener((observable, oldState, state) -> {
            if (state == Worker.State.SUCCEEDED) {
                loaded = true;
                Platform.runLater(this::resizeToContent);
            }
        });
        resizeDebounce.setOnFinished(event -> resizeToContent());
        widthProperty().addListener((observable, oldValue, newValue) -> {
            if (loaded) {
                resizeDebounce.playFromStart();
            }
        });
    }

    private void resizeToContent() {
        try {
            Object measured = engine.executeScript("Math.ceil(document.body.scrollHeight)");
            if (!(measured instanceof Number number)) {
                return;
            }
            double target = Math.max(40, Math.min(number.doubleValue() + 10, 5000));
            if (Math.abs(getPrefHeight() - target) > 2) {
                setMinHeight(target);
                setPrefHeight(target);
                webView.setPrefHeight(target);
            }
        } catch (RuntimeException ignored) {
            // 页面尚未加载完成时忽略测量失败。
        }
    }

    public WebView webView() {
        return webView;
    }

    public void setMarkdown(String markdown) {
        webView.setPageFill(javafx.scene.paint.Color.web(Theme.BACKGROUND));
        setStyle("-fx-background-color: " + Theme.BACKGROUND + ";");
        engine.loadContent(renderHtml(markdown));
    }

    /** 纯函数，便于单测。 */
    public static String renderHtml(String markdown) {
        return renderHtml(markdown, Theme.isDark());
    }

    /** 指定主题渲染，便于测试。 */
    public static String renderHtml(String markdown, boolean dark) {
        String source = markdown == null ? "" : markdown;
        Node document = PARSER.parse(source);
        String body = RENDERER.render(document);
        body = body.replace("<a href=", "<a data-href=")
                .replace("<img src=", "<img data-src=");
        String text = dark ? "#E2E8F0" : "#0F172A";
        String background = dark ? "#0B1220" : "#F8FAFC";
        String border = dark ? "#334155" : "#E2E8F0";
        String codeBg = dark ? "#1E293B" : "#F1F5F9";
        String headBg = dark ? "#1E293B" : "#F8FAFC";
        String primary = dark ? "#818CF8" : "#4F46E5";
        String link = dark ? "#A5B4FC" : "#4F46E5";
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                + "<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none';"
                + " style-src 'unsafe-inline'; script-src 'unsafe-inline';\">"
                + "<style>"
                + "html,body{margin:0;padding:0;background:" + background + ";overflow:hidden;}"
                + "body{font-family:'Inter','Microsoft YaHei',sans-serif;font-size:14px;"
                + "line-height:1.65;color:" + text + ";word-break:break-word;}"
                + "h1{font-size:22px;line-height:30px;margin:0 0 12px;}"
                + "h2{font-size:18px;line-height:26px;margin:20px 0 10px;}"
                + "h3{font-size:16px;margin:16px 0 8px;}"
                + "p{margin:0 0 10px;}"
                + "pre{background:" + codeBg + ";color:" + text + ";padding:12px;"
                + "border-radius:8px;overflow:auto;"
                + "font-family:'JetBrains Mono',Consolas,monospace;font-size:13px;}"
                + "code{font-family:'JetBrains Mono',Consolas,monospace;font-size:13px;}"
                + "table{border-collapse:collapse;width:100%;margin:10px 0;}"
                + "th,td{border:1px solid " + border + ";padding:6px 10px;text-align:left;}"
                + "th{background:" + headBg + ";}"
                + "a{color:" + link + ";text-decoration:none;}"
                + "img{max-width:100%;border-radius:6px;}"
                + "blockquote{margin:10px 0;padding:6px 12px;border-left:3px solid " + primary
                + ";background:" + codeBg + ";color:" + text + ";}"
                + "ul,ol{margin:0 0 10px 22px;}"
                + "</style></head><body>" + body + "</body></html>";
    }
}
