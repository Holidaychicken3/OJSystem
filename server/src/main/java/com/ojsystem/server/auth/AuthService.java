package com.ojsystem.server.auth;

import com.ojsystem.common.api.ErrorCode;
import com.ojsystem.common.api.LoginResponse;
import com.ojsystem.common.api.OkResponse;
import com.ojsystem.common.api.RegisterRequest;
import com.ojsystem.common.api.SessionResponse;
import com.ojsystem.common.api.UserProfile;
import com.ojsystem.common.model.AuditLog;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.User;
import com.ojsystem.server.dao.AdminDao;
import com.ojsystem.server.dao.UserDao;
import com.ojsystem.server.db.DataAccessException;
import com.ojsystem.server.http.ApiException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.time.Instant;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 登录、注销与会话校验。
 *
 * <p>错误分层：账号或口令错误返回 401 {@code AUTH_BAD_CREDENTIALS}；
 * 数据库不可用返回 503 {@code SERVICE_UNAVAILABLE}，不得混用（FR-S-12.5）。</p>
 */
public final class AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthService.class);
    public static final String ACTION_LOGIN_SUCCESS = "LOGIN_SUCCESS";
    public static final String ACTION_LOGIN_FAILED = "LOGIN_FAILED";
    public static final String ACTION_LOGOUT = "LOGOUT";
    public static final String ACTION_REGISTER = "USER_REGISTER";

    private final UserDao userDao;
    private final AdminDao adminDao;
    private final SessionStore sessions;
    private final PasswordHasher hasher;

    public AuthService(UserDao userDao, AdminDao adminDao, SessionStore sessions,
                       PasswordHasher hasher) {
        this.userDao = userDao;
        this.adminDao = adminDao;
        this.sessions = sessions;
        this.hasher = hasher;
    }

    public LoginResponse login(String account, String password, String sourceAddress) {
        if (account == null || account.isBlank() || password == null || password.isEmpty()) {
            throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST, "账号与密码不能为空");
        }

        User user = findUser(account.trim());
        boolean verified = user == null
                ? hasher.verifyDummy(password.toCharArray())
                : hasher.verify(password.toCharArray(), user.passwordHash());

        if (user == null || !verified) {
            auditOrReject(ACTION_LOGIN_FAILED, null, sourceAddress, "reason=AUTH_BAD_CREDENTIALS");
            throw new ApiException(ErrorCode.AUTH_BAD_CREDENTIALS);
        }
        if (!user.enabled()) {
            auditOrReject(ACTION_LOGIN_FAILED, user.id(), sourceAddress, "reason=ACCOUNT_DISABLED");
            throw new ApiException(ErrorCode.ACCOUNT_DISABLED);
        }

        Session session = sessions.create(user);
        try {
            audit(ACTION_LOGIN_SUCCESS, user.id(), sourceAddress, "role=" + user.role().name());
        } catch (DataAccessException e) {
            // R-04 默认口径：登录审计写入失败时阻断登录，不静默放行
            sessions.invalidate(session.token());
            log.error("Login blocked because audit insert failed | userId={}", user.id());
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
        }

        UserProfile profile = UserProfile.from(user);
        log.info("Login succeeded | userId={} | role={} | source={}", user.id(), user.role(), sourceAddress);
        return new LoginResponse(session.token(), session.expiresAt().toEpochMilli(), profile);
    }

    /** 公开注册：创建学生或教师账号并直接建立会话。 */
    public LoginResponse register(RegisterRequest request, String sourceAddress) {
        if (request == null) {
            throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST, "请求体不能为空");
        }
        Role role = parseRole(request.role());
        String account = request.account() == null ? "" : request.account().trim();
        if (!account.matches("[A-Za-z0-9_-]{3,32}")) {
            throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST,
                    "学号/工号需为 3~32 位字母、数字或下划线");
        }
        String password = request.password() == null ? "" : request.password();
        if (password.length() < 6 || password.length() > 64) {
            throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST, "密码长度需为 6~64 位");
        }
        String className = request.className() == null ? "" : request.className().trim();
        if (role == Role.STUDENT && className.isEmpty()) {
            throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST, "学生注册需填写班级");
        }
        if (className.length() > 64) {
            throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST, "班级名称不能超过 64 个字符");
        }
        if (findUser(account) != null) {
            throw new ApiException(ErrorCode.ACCOUNT_EXISTS);
        }

        User created;
        try {
            created = userDao.insert(new User(null, account, account,
                    hasher.hash(password.toCharArray()), role,
                    className.isEmpty() ? null : className, true, null, null));
        } catch (DataAccessException e) {
            if (isDuplicateAccount(e)) {
                throw new ApiException(ErrorCode.ACCOUNT_EXISTS);
            }
            log.error("User registration failed | account={}", account, e);
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
        }

        try {
            audit(ACTION_REGISTER, created.id(), sourceAddress, "role=" + created.role().name());
        } catch (DataAccessException e) {
            log.warn("Register audit insert failed | userId={}", created.id());
        }

        Session session = sessions.create(created);
        log.info("Register succeeded | userId={} | role={} | source={}",
                created.id(), created.role(), sourceAddress);
        return new LoginResponse(session.token(), session.expiresAt().toEpochMilli(),
                UserProfile.from(created));
    }

    private static Role parseRole(String raw) {
        String value = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT);
        if ("STUDENT".equals(value)) {
            return Role.STUDENT;
        }
        if ("TEACHER".equals(value)) {
            return Role.TEACHER;
        }
        throw new ApiException(ErrorCode.PROTOCOL_INVALID_REQUEST, "请选择用户类型");
    }

    private static boolean isDuplicateAccount(Throwable error) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (current instanceof SQLIntegrityConstraintViolationException) {
                return true;
            }
        }
        return false;
    }

    public SessionResponse session(String token) {
        Session session = requireSession(token);
        return new SessionResponse(session.expiresAt().toEpochMilli(), session.profile());
    }

    public OkResponse logout(String token, String sourceAddress) {
        Session session = requireSession(token);
        sessions.invalidate(token);
        try {
            audit(ACTION_LOGOUT, session.userId(), sourceAddress, null);
        } catch (DataAccessException e) {
            // R-04：登录与提交阻断，其余操作仅告警
            log.warn("Logout audit insert failed | userId={}", session.userId());
        }
        log.info("Logout succeeded | userId={} | source={}", session.userId(), sourceAddress);
        return OkResponse.yes();
    }

    public Session requireSession(String token) {
        return sessions.find(token).orElseThrow(() -> new ApiException(ErrorCode.AUTH_UNAUTHORIZED));
    }

    private User findUser(String account) {
        try {
            return userDao.findByAccount(account).orElse(null);
        } catch (DataAccessException e) {
            log.error("User lookup failed | source=login", e);
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
        }
    }

    private void auditOrReject(String action, Long userId, String sourceAddress, String detail) {
        try {
            audit(action, userId, sourceAddress, detail);
        } catch (DataAccessException e) {
            log.error("Login audit insert failed, request rejected | action={}", action);
            throw new ApiException(ErrorCode.SERVICE_UNAVAILABLE);
        }
    }

    private void audit(String action, Long userId, String sourceAddress, String detail) {
        adminDao.insertAudit(new AuditLog(null, userId, action, null, null, sourceAddress, detail,
                Instant.now()));
    }
}
