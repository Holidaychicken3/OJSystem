package com.ojsystem.server.dao;

import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.TestDatabase;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;

/** DAO 测试基类：准备测试库、清空数据、提供连接。 */
abstract class DaoTestSupport {

    protected ConnectionProvider provider;

    @BeforeAll
    static void prepareDatabase() {
        TestDatabase.prepare();
    }

    @BeforeEach
    void resetDatabase() {
        TestDatabase.clearData();
        provider = TestDatabase.provider();
    }
}
