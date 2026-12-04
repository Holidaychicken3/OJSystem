package com.ojsystem.server.db;

import java.sql.Connection;
import java.sql.SQLException;

/** 连接来源抽象，便于后续替换连接池或在测试中注入替身。 */
@FunctionalInterface
public interface ConnectionProvider {

    Connection getConnection() throws SQLException;
}
