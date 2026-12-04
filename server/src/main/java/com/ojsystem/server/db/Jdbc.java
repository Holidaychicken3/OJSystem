package com.ojsystem.server.db;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

/** 轻量 JDBC 辅助：连接、事务、插入主键与 UTC 时间转换。 */
public final class Jdbc {

    /** 允许函数体抛出 SQLException 的通用工作单元。 */
    @FunctionalInterface
    public interface Work<T, R> {
        R apply(T value) throws SQLException;
    }

    /** 参数绑定。 */
    @FunctionalInterface
    public interface Binder {
        void bind(PreparedStatement statement) throws SQLException;
    }

    public static <T> T withConnection(ConnectionProvider provider, Work<Connection, T> work) {
        try (Connection connection = provider.getConnection()) {
            return work.apply(connection);
        } catch (SQLException e) {
            throw new DataAccessException("数据库操作失败：" + e.getMessage(), e);
        }
    }

    /**
     * 在同一事务内执行工作单元。SQLException 与 RuntimeException 均回滚。
     *
     * <p>事务边界由调用方显式选择：发布题目、判题结果落库等需要多表一致性的操作使用本方法；
     * 单表读写使用 {@link #withConnection}。</p>
     */
    public static <T> T inTransaction(ConnectionProvider provider, Work<Connection, T> work) {
        Connection connection = null;
        try {
            connection = provider.getConnection();
            boolean autoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try {
                T result = work.apply(connection);
                connection.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                rollbackQuietly(connection);
                throw e;
            } finally {
                restoreAutoCommit(connection, autoCommit);
            }
        } catch (SQLException e) {
            throw new DataAccessException("事务执行失败：" + e.getMessage(), e);
        } finally {
            closeQuietly(connection);
        }
    }

    /** 执行 INSERT 并返回自增主键。 */
    public static long insert(Connection connection, String sql, Binder binder) throws SQLException {
        try (PreparedStatement statement =
                     connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            binder.bind(statement);
            statement.executeUpdate();
            try (ResultSet keys = statement.getGeneratedKeys()) {
                if (keys.next()) {
                    return keys.getLong(1);
                }
                throw new SQLException("INSERT 未返回自增主键");
            }
        }
    }

    /** 执行 UPDATE/DELETE，返回影响行数。 */
    public static int update(Connection connection, String sql, Binder binder) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            binder.bind(statement);
            return statement.executeUpdate();
        }
    }

    /** 读取 DATETIME(3)，按 UTC 解释为 Instant。 */
    public static Instant getInstant(ResultSet resultSet, String column) throws SQLException {
        LocalDateTime value = resultSet.getObject(column, LocalDateTime.class);
        return value == null ? null : value.toInstant(ZoneOffset.UTC);
    }

    /** 写入 Instant，按 UTC 存为 DATETIME(3)。 */
    public static void setInstant(PreparedStatement statement, int index, Instant value)
            throws SQLException {
        statement.setObject(index, value == null ? null : LocalDateTime.ofInstant(value, ZoneOffset.UTC));
    }

    private static void rollbackQuietly(Connection connection) {
        try {
            connection.rollback();
        } catch (SQLException ignored) {
            // 回滚失败不覆盖原始异常
        }
    }

    private static void restoreAutoCommit(Connection connection, boolean autoCommit) {
        try {
            connection.setAutoCommit(autoCommit);
        } catch (SQLException ignored) {
            // 关闭连接时由驱动兜底
        }
    }

    private static void closeQuietly(Connection connection) {
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException ignored) {
                // 关闭失败不影响结果
            }
        }
    }

    private Jdbc() {
    }
}
