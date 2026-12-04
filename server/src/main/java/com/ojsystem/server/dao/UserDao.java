package com.ojsystem.server.dao;

import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.User;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.Jdbc;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** 用户表访问。 */
public final class UserDao {

    private static final String COLUMNS =
            "id, account, display_name, password_hash, role, class_name, enabled, created_at, updated_at";

    private final ConnectionProvider provider;

    public UserDao(ConnectionProvider provider) {
        this.provider = provider;
    }

    public User insert(User user) {
        Instant now = Instant.now();
        Instant createdAt = user.createdAt() == null ? now : user.createdAt();
        Instant updatedAt = user.updatedAt() == null ? createdAt : user.updatedAt();
        return Jdbc.withConnection(provider, connection -> {
            long id = Jdbc.insert(connection,
                    "INSERT INTO app_user (account, display_name, password_hash, role, class_name,"
                            + " enabled, created_at, updated_at) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    statement -> {
                        statement.setString(1, user.account());
                        statement.setString(2, user.displayName());
                        statement.setString(3, user.passwordHash());
                        statement.setString(4, user.role().name());
                        statement.setString(5, user.className());
                        statement.setBoolean(6, user.enabled());
                        Jdbc.setInstant(statement, 7, createdAt);
                        Jdbc.setInstant(statement, 8, updatedAt);
                    });
            return new User(id, user.account(), user.displayName(), user.passwordHash(),
                    user.role(), user.className(), user.enabled(), createdAt, updatedAt);
        });
    }

    public Optional<User> findById(long id) {
        return Jdbc.withConnection(provider, connection -> {
            try (var statement = connection.prepareStatement(
                    "SELECT " + COLUMNS + " FROM app_user WHERE id = ?")) {
                statement.setLong(1, id);
                try (ResultSet resultSet = statement.executeQuery()) {
                    return resultSet.next() ? Optional.of(map(resultSet)) : Optional.empty();
                }
            }
        });
    }

    public Optional<User> findByAccount(String account) {
        return Jdbc.withConnection(provider, connection -> {
            try (var statement = connection.prepareStatement(
                    "SELECT " + COLUMNS + " FROM app_user WHERE account = ?")) {
                statement.setString(1, account);
                try (ResultSet resultSet = statement.executeQuery()) {
                    return resultSet.next() ? Optional.of(map(resultSet)) : Optional.empty();
                }
            }
        });
    }

    /** 按班级查询学生，按学号排序，支撑“按班级统计”入口。 */
    public List<User> findByClassName(String className) {
        return Jdbc.withConnection(provider, connection -> {
            try (var statement = connection.prepareStatement(
                    "SELECT " + COLUMNS + " FROM app_user WHERE class_name = ? ORDER BY account")) {
                statement.setString(1, className);
                try (ResultSet resultSet = statement.executeQuery()) {
                    List<User> users = new java.util.ArrayList<>();
                    while (resultSet.next()) {
                        users.add(map(resultSet));
                    }
                    return users;
                }
            }
        });
    }

    public boolean updatePasswordHash(long id, String passwordHash) {
        return Jdbc.withConnection(provider, connection -> Jdbc.update(connection,
                "UPDATE app_user SET password_hash = ?, updated_at = ? WHERE id = ?",
                statement -> {
                    statement.setString(1, passwordHash);
                    Jdbc.setInstant(statement, 2, Instant.now());
                    statement.setLong(3, id);
                }) == 1);
    }

    public boolean setEnabled(long id, boolean enabled) {
        return Jdbc.withConnection(provider, connection -> Jdbc.update(connection,
                "UPDATE app_user SET enabled = ?, updated_at = ? WHERE id = ?",
                statement -> {
                    statement.setBoolean(1, enabled);
                    Jdbc.setInstant(statement, 2, Instant.now());
                    statement.setLong(3, id);
                }) == 1);
    }

    public long count() {
        return Jdbc.withConnection(provider, connection -> {
            try (var statement = connection.createStatement();
                 ResultSet resultSet = statement.executeQuery("SELECT COUNT(*) FROM app_user")) {
                resultSet.next();
                return resultSet.getLong(1);
            }
        });
    }

    private static User map(ResultSet resultSet) throws SQLException {
        return new User(
                resultSet.getLong("id"),
                resultSet.getString("account"),
                resultSet.getString("display_name"),
                resultSet.getString("password_hash"),
                Role.valueOf(resultSet.getString("role")),
                resultSet.getString("class_name"),
                resultSet.getBoolean("enabled"),
                Jdbc.getInstant(resultSet, "created_at"),
                Jdbc.getInstant(resultSet, "updated_at"));
    }
}
