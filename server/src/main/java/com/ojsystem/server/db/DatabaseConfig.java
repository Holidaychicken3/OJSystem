package com.ojsystem.server.db;

import com.ojsystem.common.config.AppConfig;

/**
 * 数据库连接配置。
 *
 * <p>敏感信息不写入仓库，统一从 {@code config/ojsystem.properties}、环境变量或 JVM 系统属性读取：</p>
 * <ul>
 *   <li>{@code MYSQL_HOST}（默认 localhost）</li>
 *   <li>{@code MYSQL_PORT}（默认 3306）</li>
 *   <li>{@code MYSQL_USER}（默认 root）</li>
 *   <li>{@code MYSQL_PASSWORD}（必填）</li>
 *   <li>{@code OJS_DB_NAME}（默认 ojsystem）、{@code OJS_DB_URL}（可选，整串覆盖）</li>
 *   <li>测试库：{@code OJS_TEST_DB_NAME}（默认 ojsystem_test）、{@code OJS_TEST_DB_URL}（可选）</li>
 * </ul>
 */
public final class DatabaseConfig {

    private static final String PARAMETERS =
            "useUnicode=true&characterEncoding=UTF-8&serverTimezone=UTC"
                    + "&useSSL=false&allowPublicKeyRetrieval=true";

    private final String url;
    private final String user;
    private final String password;

    private DatabaseConfig(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    /** 业务库配置（默认 ojsystem）。 */
    public static DatabaseConfig fromEnvironment() {
        String url = env("OJS_DB_URL", jdbcUrl(env("OJS_DB_NAME", "ojsystem")));
        return new DatabaseConfig(url, env("MYSQL_USER", "root"), requiredPassword());
    }

    /** 测试库配置（默认 ojsystem_test）。 */
    public static DatabaseConfig forTestDatabase() {
        String url = env("OJS_TEST_DB_URL", jdbcUrl(env("OJS_TEST_DB_NAME", "ojsystem_test")));
        return new DatabaseConfig(url, env("MYSQL_USER", "root"), requiredPassword());
    }

    /** 按库名拼装 JDBC URL；库名传空串时用于建立不指定库的连接。 */
    public static String jdbcUrl(String database) {
        String host = env("MYSQL_HOST", "localhost");
        String port = env("MYSQL_PORT", "3306");
        return "jdbc:mysql://" + host + ":" + port + "/" + database + "?" + PARAMETERS;
    }

    public String url() {
        return url;
    }

    public String user() {
        return user;
    }

    public String password() {
        return password;
    }

    private static String requiredPassword() {
        String value = AppConfig.get("MYSQL_PASSWORD", null);
        if (value == null || value.isEmpty()) {
            throw new IllegalStateException(
                    "MYSQL_PASSWORD 未配置，无法连接 MySQL；请在 config/ojsystem.properties 中填写，"
                            + "或设置同名环境变量");
        }
        return value;
    }

    private static String env(String name, String defaultValue) {
        return AppConfig.get(name, defaultValue);
    }
}
