package com.ojsystem.server.db;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

/**
 * 测试库工具：创建 ojsystem_test、执行建表/回滚脚本、清空数据。
 *
 * <p>依赖环境变量 MYSQL_PASSWORD；库名可用 OJS_TEST_DB_NAME 覆盖。</p>
 */
public final class TestDatabase {

    private static final List<String> TABLES = List.of(
            "submission_status_event", "audit_log", "approval", "ai_analysis", "case_result",
            "judge_record", "submission", "test_case", "problem_version", "problem", "app_user");

    private static final DatabaseConfig CONFIG = DatabaseConfig.forTestDatabase();

    public static void prepare() {
        createDatabase();
        applySchema();
    }

    public static ConnectionProvider provider() {
        return new DriverManagerConnectionProvider(CONFIG);
    }

    public static void createDatabase() {
        String database = testDatabaseName();
        if (!database.matches("[A-Za-z0-9_]+")) {
            throw new IllegalStateException("非法的测试库名：" + database);
        }
        String url = DatabaseConfig.jdbcUrl("");
        try (Connection connection =
                     DriverManager.getConnection(url, CONFIG.user(), CONFIG.password());
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE IF NOT EXISTS `" + database + "`"
                    + " CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci");
        } catch (SQLException e) {
            throw new DataAccessException("创建测试库失败：" + e.getMessage(), e);
        }
    }

    public static void applySchema() {
        executeScript("db/01_schema.sql");
        executeScript("db/03_s5_teacher.sql");
        executeScript("db/04_s6_student.sql");
    }

    public static void rollbackSchema() {
        executeScript("db/99_rollback.sql");
    }

    /** 清空全部业务表，保证用例之间互不影响。 */
    public static void clearData() {
        try (Connection connection =
                     DriverManager.getConnection(CONFIG.url(), CONFIG.user(), CONFIG.password());
             Statement statement = connection.createStatement()) {
            statement.execute("SET FOREIGN_KEY_CHECKS = 0");
            try {
                for (String table : TABLES) {
                    statement.execute("TRUNCATE TABLE `" + table + "`");
                }
            } finally {
                statement.execute("SET FOREIGN_KEY_CHECKS = 1");
            }
        } catch (SQLException e) {
            throw new DataAccessException("清空测试数据失败：" + e.getMessage(), e);
        }
    }

    public static int countTables() {
        try (Connection connection =
                     DriverManager.getConnection(CONFIG.url(), CONFIG.user(), CONFIG.password());
             Statement statement = connection.createStatement();
             ResultSet resultSet = statement.executeQuery(
                     "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE()")) {
            resultSet.next();
            return resultSet.getInt(1);
        } catch (SQLException e) {
            throw new DataAccessException("统计表数量失败：" + e.getMessage(), e);
        }
    }

    private static String testDatabaseName() {
        String value = System.getenv("OJS_TEST_DB_NAME");
        return value == null || value.isBlank() ? "ojsystem_test" : value;
    }

    private static void executeScript(String resource) {
        String script = readResource(resource);
        try (Connection connection =
                     DriverManager.getConnection(CONFIG.url(), CONFIG.user(), CONFIG.password());
             Statement statement = connection.createStatement()) {
            for (String sql : splitStatements(script)) {
                statement.execute(sql);
            }
        } catch (SQLException e) {
            throw new DataAccessException("执行脚本失败 " + resource + "：" + e.getMessage(), e);
        }
    }

    private static String readResource(String resource) {
        try (InputStream input = TestDatabase.class.getClassLoader().getResourceAsStream(resource)) {
            if (input == null) {
                throw new IllegalStateException("找不到脚本：" + resource);
            }
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new DataAccessException("读取脚本失败 " + resource, e);
        }
    }

    /** 去掉行注释后按分号切分；脚本中不含存储过程，切分是安全的。 */
    private static List<String> splitStatements(String script) {
        StringBuilder cleaned = new StringBuilder();
        for (String line : script.split("\\R")) {
            int comment = line.indexOf("--");
            cleaned.append(comment >= 0 ? line.substring(0, comment) : line).append('\n');
        }
        return java.util.Arrays.stream(cleaned.toString().split(";"))
                .map(String::trim)
                .filter(sql -> !sql.isEmpty())
                .toList();
    }

    private TestDatabase() {
    }
}
