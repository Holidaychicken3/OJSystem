package com.ojsystem.client.ui;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import javafx.scene.Parent;
import javafx.scene.control.DialogPane;

/**
 * 设计令牌：颜色、字体、间距与状态映射。
 *
 * <p>颜色在启动时根据操作系统浅色/深色模式初始化，界面内联样式统一从此处取值，
 * 因此切换主题后所有页面保持一致。</p>
 */
public final class Theme {

    public static String PRIMARY = "#4F46E5";
    public static String PRIMARY_HOVER = "#4338CA";
    public static String PRIMARY_SOFT = "#EEF2FF";
    public static String SUCCESS = "#16A34A";
    public static String WARNING = "#D97706";
    public static String DANGER = "#DC2626";
    public static String INFO = "#2563EB";
    public static String TEXT_PRIMARY = "#0F172A";
    public static String TEXT_SECONDARY = "#475569";
    public static String TEXT_MUTED = "#94A3B8";
    public static String BORDER = "#E2E8F0";
    public static String BACKGROUND = "#F8FAFC";
    public static String SURFACE = "#FFFFFF";
    public static String CODE_BG = "#FFFFFF";
    public static String CODE_TEXT = "#0F172A";
    public static String CODE_INLINE_BG = "#F1F5F9";

    public static final String FONT_UI = "'Inter', 'Microsoft YaHei', 'Source Han Sans SC', sans-serif";
    public static final String FONT_CODE = "'JetBrains Mono', 'Consolas', monospace";

    public static final double SIDEBAR_WIDTH = 220;
    public static final double TOP_BAR_HEIGHT = 56;
    public static final double CARD_RADIUS = 10;

    private static boolean dark;

    private Theme() {
    }

    public static boolean isDark() {
        return dark;
    }

    /** 切换浅色/深色调色板。 */
    public static void apply(boolean darkMode) {
        dark = darkMode;
        if (darkMode) {
            PRIMARY = "#818CF8";
            PRIMARY_HOVER = "#A5B4FC";
            PRIMARY_SOFT = "#1E293B";
            SUCCESS = "#22C55E";
            WARNING = "#F59E0B";
            DANGER = "#F87171";
            INFO = "#60A5FA";
            TEXT_PRIMARY = "#E2E8F0";
            TEXT_SECONDARY = "#CBD5E1";
            TEXT_MUTED = "#94A3B8";
            BORDER = "#334155";
            BACKGROUND = "#0B1220";
            SURFACE = "#111827";
            CODE_BG = "#0B1220";
            CODE_TEXT = "#E2E8F0";
            CODE_INLINE_BG = "#1E293B";
        } else {
            PRIMARY = "#4F46E5";
            PRIMARY_HOVER = "#4338CA";
            PRIMARY_SOFT = "#EEF2FF";
            SUCCESS = "#16A34A";
            WARNING = "#D97706";
            DANGER = "#DC2626";
            INFO = "#2563EB";
            TEXT_PRIMARY = "#0F172A";
            TEXT_SECONDARY = "#475569";
            TEXT_MUTED = "#94A3B8";
            BORDER = "#E2E8F0";
            BACKGROUND = "#F8FAFC";
            SURFACE = "#FFFFFF";
            CODE_BG = "#FFFFFF";
            CODE_TEXT = "#0F172A";
            CODE_INLINE_BG = "#F1F5F9";
        }
    }

    /** 给根节点附加主题样式类，供 oj.css 覆盖。 */
    public static void applyTo(Parent root) {
        if (root == null) {
            return;
        }
        if (dark) {
            if (!root.getStyleClass().contains("theme-dark")) {
                root.getStyleClass().add("theme-dark");
            }
        } else {
            root.getStyleClass().remove("theme-dark");
        }
    }

    /** 让弹窗背景与系统主题一致：附加主题样式类并挂载统一界面样式表。 */
    public static void applyToDialog(DialogPane pane) {
        if (pane == null) {
            return;
        }
        applyTo(pane);
        var css = Theme.class.getResource("/css/oj.css");
        if (css != null) {
            String url = css.toExternalForm();
            if (!pane.getStylesheets().contains(url)) {
                pane.getStylesheets().add(url);
            }
        }
    }

    /** 读取 Windows 应用浅色模式设置；读取失败默认浅色。 */
    public static boolean detectSystemDark() {
        String os = System.getProperty("os.name", "");
        if (!os.toLowerCase().contains("win")) {
            return false;
        }
        Process process = null;
        try {
            process = new ProcessBuilder("reg", "query",
                    "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
                    "/v", "AppsUseLightTheme")
                    .redirectErrorStream(true)
                    .start();
            if (!process.waitFor(1, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return false;
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                    process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    if (line.contains("AppsUseLightTheme")) {
                        return line.trim().endsWith("0x0");
                    }
                }
            }
        } catch (Exception ignored) {
            // 读取失败按浅色处理
        } finally {
            if (process != null && process.isAlive()) {
                process.destroyForcibly();
            }
        }
        return false;
    }
}
