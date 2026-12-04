package com.ojsystem.server.db;

/**
 * 数据库连接配置。
 *
 * <p>所有敏感信息只从环境变量读取，不写入仓库：</p>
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
        String value = System.getenv("MYSQL_PASSWORD");
        if (value == null || value.isEmpty()) {
            throw new IllegalStateException(
                    "环境变量 MYSQL_PASSWORD 未设置，无法连接 MySQL；请先设置后再运行测试或服务端");
        }
        return value;
    }

    private static String env(String name, String defaultValue) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? defaultValue : value;
    }
}
