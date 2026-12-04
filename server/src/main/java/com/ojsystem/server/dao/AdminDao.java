package com.ojsystem.server.dao;

import com.ojsystem.common.model.Approval;
import com.ojsystem.common.model.ApprovalAction;
import com.ojsystem.common.model.AuditLog;
import com.ojsystem.server.db.ConnectionProvider;
import com.ojsystem.server.db.Jdbc;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** 审批记录与审计日志访问。 */
public final class AdminDao {

    private static final String APPROVAL_COLUMNS =
            "id, action, object_type, object_id, object_version, operator_id, operated_at,"
                    + " conclusion, comment";

    private static final String AUDIT_COLUMNS =
            "id, user_id, action, object_type, object_id, source_address, detail, created_at";

    private final ConnectionProvider provider;

    public AdminDao(ConnectionProvider provider) {
        this.provider = provider;
    }

    public Approval insertApproval(Approval approval) {
        Instant operatedAt = approval.operatedAt() == null ? Instant.now() : approval.operatedAt();
        return Jdbc.withConnection(provider, connection -> {
            long id = Jdbc.insert(connection,
                    "INSERT INTO approval (action, object_type, object_id, object_version,"
                            + " operator_id, operated_at, conclusion, comment)"
                            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                    statement -> {
                        statement.setString(1, approval.action().name());
                        statement.setString(2, approval.objectType());
                        statement.setLong(3, approval.objectId());
                        statement.setObject(4, approval.objectVersion(), Types.INTEGER);
                        statement.setLong(5, approval.operatorId());
                        Jdbc.setInstant(statement, 6, operatedAt);
                        statement.setString(7, approval.conclusion());
                        statement.setString(8, approval.comment());
                    });
            return new Approval(id, approval.action(), approval.objectType(), approval.objectId(),
                    approval.objectVersion(), approval.operatorId(), operatedAt,
                    approval.conclusion(), approval.comment());
        });
    }

    public List<Approval> listApprovals(String objectType, long objectId) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + APPROVAL_COLUMNS
                            + " FROM approval WHERE object_type = ? AND object_id = ?"
                            + " ORDER BY operated_at, id")) {
                statement.setString(1, objectType);
                statement.setLong(2, objectId);
                try (ResultSet resultSet = statement.executeQuery()) {
                    List<Approval> approvals = new ArrayList<>();
                    while (resultSet.next()) {
                        approvals.add(mapApproval(resultSet));
                    }
                    return approvals;
                }
            }
        });
    }

    public AuditLog insertAudit(AuditLog auditLog) {
        Instant createdAt = auditLog.createdAt() == null ? Instant.now() : auditLog.createdAt();
        return Jdbc.withConnection(provider, connection -> {
            long id = Jdbc.insert(connection,
                    "INSERT INTO audit_log (user_id, action, object_type, object_id,"
                            + " source_address, detail, created_at) VALUES (?, ?, ?, ?, ?, ?, ?)",
                    statement -> {
                        statement.setObject(1, auditLog.userId(), Types.BIGINT);
                        statement.setString(2, auditLog.action());
                        statement.setString(3, auditLog.objectType());
                        statement.setString(4, auditLog.objectId());
                        statement.setString(5, auditLog.sourceAddress());
                        statement.setString(6, auditLog.detail());
                        Jdbc.setInstant(statement, 7, createdAt);
                    });
            return new AuditLog(id, auditLog.userId(), auditLog.action(), auditLog.objectType(),
                    auditLog.objectId(), auditLog.sourceAddress(), auditLog.detail(), createdAt);
        });
    }

    /** 按操作人与时间范围查询审计记录，时间参数不得为 null（可用 Instant.EPOCH）。 */
    public List<AuditLog> findAuditByUser(long userId, Instant from, Instant to, int limit) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + AUDIT_COLUMNS
                            + " FROM audit_log WHERE user_id = ? AND created_at >= ?"
                            + " AND created_at <= ? ORDER BY created_at DESC, id DESC LIMIT ?")) {
                statement.setLong(1, userId);
                Jdbc.setInstant(statement, 2, from);
                Jdbc.setInstant(statement, 3, to);
                statement.setInt(4, limit);
                return readAudit(statement);
            }
        });
    }

    /** 按动作与时间范围查询审计记录，时间参数不得为 null。 */
    public List<AuditLog> findAuditByAction(String action, Instant from, Instant to, int limit) {
        return Jdbc.withConnection(provider, connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT " + AUDIT_COLUMNS
                            + " FROM audit_log WHERE action = ? AND created_at >= ?"
                            + " AND created_at <= ? ORDER BY created_at DESC, id DESC LIMIT ?")) {
                statement.setString(1, action);
                Jdbc.setInstant(statement, 2, from);
                Jdbc.setInstant(statement, 3, to);
                statement.setInt(4, limit);
                return readAudit(statement);
            }
        });
    }

    public long countAudit() {
        return Jdbc.withConnection(provider, connection -> {
            try (var statement = connection.createStatement();
                 ResultSet resultSet = statement.executeQuery("SELECT COUNT(*) FROM audit_log")) {
                resultSet.next();
                return resultSet.getLong(1);
            }
        });
    }

    private static List<AuditLog> readAudit(PreparedStatement statement) throws SQLException {
        try (ResultSet resultSet = statement.executeQuery()) {
            List<AuditLog> logs = new ArrayList<>();
            while (resultSet.next()) {
                logs.add(mapAudit(resultSet));
            }
            return logs;
        }
    }

    private static Approval mapApproval(ResultSet resultSet) throws SQLException {
        int version = resultSet.getInt("object_version");
        Integer objectVersion = resultSet.wasNull() ? null : version;
        return new Approval(
                resultSet.getLong("id"),
                ApprovalAction.valueOf(resultSet.getString("action")),
                resultSet.getString("object_type"),
                resultSet.getLong("object_id"),
                objectVersion,
                resultSet.getLong("operator_id"),
                Jdbc.getInstant(resultSet, "operated_at"),
                resultSet.getString("conclusion"),
                resultSet.getString("comment"));
    }

    private static AuditLog mapAudit(ResultSet resultSet) throws SQLException {
        long userIdRaw = resultSet.getLong("user_id");
        Long userId = resultSet.wasNull() ? null : userIdRaw;
        return new AuditLog(
                resultSet.getLong("id"),
                userId,
                resultSet.getString("action"),
                resultSet.getString("object_type"),
                resultSet.getString("object_id"),
                resultSet.getString("source_address"),
                resultSet.getString("detail"),
                Jdbc.getInstant(resultSet, "created_at"));
    }
}
