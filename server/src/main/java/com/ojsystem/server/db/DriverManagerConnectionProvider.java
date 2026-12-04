package com.ojsystem.server.db;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;

/**
 * 基于 {@link DriverManager} 的连接提供者。
 *
 * <p>S2 阶段按“一次操作一个连接”使用，不引入连接池依赖；并发压力在 S9 评估后再决定是否加池。</p>
 */
public final class DriverManagerConnectionProvider implements ConnectionProvider {

    private final DatabaseConfig config;

    public DriverManagerConnectionProvider(DatabaseConfig config) {
        this.config = config;
        // exec:java 等场景下线程上下文类加载器可能看不到 JDBC 服务声明，显式注册驱动
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("缺少 MySQL JDBC 驱动 mysql-connector-j", e);
        }
    }

    @Override
    public Connection getConnection() throws SQLException {
        return DriverManager.getConnection(config.url(), config.user(), config.password());
    }
}
