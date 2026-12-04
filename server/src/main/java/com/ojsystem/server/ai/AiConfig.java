package com.ojsystem.server.ai;

import java.time.Duration;

/**
 * AI 分析配置（S7 §11）。生产从环境变量读取，测试可直接构造。
 *
 * <p>API Key 读取顺序：{@code OJS_AI_API_KEY} → {@code DEEPSEEK_API_MYKEY}；
 * 二者均为空时不发送 {@code Authorization} 头。日志与响应不得包含 Key。</p>
 */
public record AiConfig(
        boolean enabled,
        String baseUrl,
        String apiKey,
        String model,
        Duration timeout,
        int maxRetries,
        int concurrency,
        int maxInputChars,
        int teachingMaxItems) {

    public static final String ENV_API_KEY = "OJS_AI_API_KEY";
    public static final String ENV_DEEPSEEK_API_KEY = "DEEPSEEK_API_MYKEY";

    public static AiConfig fromEnvironment() {
        return new AiConfig(
                !"false".equalsIgnoreCase(env("OJS_AI_ENABLED", "true").trim()),
                env("OJS_AI_BASE_URL", "https://api.deepseek.com").trim(),
                apiKeyFromEnvironment(),
                env("OJS_AI_MODEL", "deepseek-chat").trim(),
                Duration.ofSeconds(longEnv("OJS_AI_TIMEOUT_SECONDS", 60)),
                intEnv("OJS_AI_MAX_RETRIES", 1),
                intEnv("OJS_AI_CONCURRENCY", 2),
                intEnv("OJS_AI_MAX_INPUT_CHARS", 60_000),
                intEnv("OJS_AI_TEACHING_MAX_ITEMS", 50));
    }

    /** 未启用或缺少端点/模型时视为未配置，任务直接失败。 */
    public boolean configured() {
        return enabled && !baseUrl.isBlank() && !model.isBlank();
    }

    /** 可写入日志的描述，不含 API Key。 */
    public String describe() {
        return "enabled=" + enabled + ", baseUrl=" + (baseUrl.isBlank() ? "<empty>" : baseUrl)
                + ", model=" + (model.isBlank() ? "<empty>" : model)
                + ", concurrency=" + concurrency;
    }

    public String chatCompletionsUrl() {
        String base = baseUrl == null ? "" : baseUrl.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/chat/completions";
    }

    private static String apiKeyFromEnvironment() {
        String value = System.getenv(ENV_API_KEY);
        if (value != null && !value.isBlank()) {
            return value.trim();
        }
        String fallback = System.getenv(ENV_DEEPSEEK_API_KEY);
        return fallback == null ? "" : fallback.trim();
    }

    private static String env(String name, String defaultValue) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? defaultValue : value;
    }

    private static int intEnv(String name, int defaultValue) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            int parsed = Integer.parseInt(value.trim());
            return parsed >= 0 ? parsed : defaultValue;
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    private static long longEnv(String name, long defaultValue) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            long parsed = Long.parseLong(value.trim());
            return parsed > 0 ? parsed : defaultValue;
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }
}
