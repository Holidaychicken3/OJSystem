package com.ojsystem.server.dao;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.User;
import com.ojsystem.server.db.Fixtures;
import com.ojsystem.server.db.TestDatabase;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** 建表脚本幂等与回滚后重建。 */
class SchemaTest {

    @BeforeAll
    static void prepareDatabase() {
        TestDatabase.prepare();
    }

    @BeforeEach
    void resetDatabase() {
        TestDatabase.clearData();
    }

    @Test
    void schemaScriptIsIdempotent() {
        TestDatabase.applySchema();
        TestDatabase.applySchema();
        assertEquals(11, TestDatabase.countTables());
    }

    @Test
    void rollbackAndRecreate() {
        TestDatabase.rollbackSchema();
        try {
            assertEquals(0, TestDatabase.countTables());
        } finally {
            TestDatabase.applySchema();
        }
        assertEquals(11, TestDatabase.countTables());

        UserDao userDao = new UserDao(TestDatabase.provider());
        User user = userDao.insert(Fixtures.user("20230001", Role.STUDENT, "计算机2301"));
        assertNotNull(user.id());
        assertEquals(1, userDao.count());
    }
}
