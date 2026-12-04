package com.ojsystem.server.auth;

import com.ojsystem.common.model.User;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 内存会话存储（S3 单实例方案）。
 *
 * <p>令牌为 32 字节随机数（Base64URL 无填充）；服务端重启后会话失效，
 * 客户端通过 401 回到登录页。多实例部署需在 S8/S9 改为共享存储。</p>
 */
public final class SessionStore {

    private static final int TOKEN_BYTES = 32;

    private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final Duration ttl;
    private final Clock clock;

    public SessionStore(Duration ttl, Clock clock) {
        if (ttl == null || ttl.isNegative() || ttl.isZero()) {
            throw new IllegalArgumentException("会话有效期必须为正数");
        }
        this.ttl = ttl;
        this.clock = clock;
    }

    public Session create(User user) {
        Instant now = clock.instant();
        Session session = Session.create(newToken(), user, now, now.plus(ttl));
        sessions.put(session.token(), session);
        purgeExpired(now);
        return session;
    }

    /** 查询有效会话；过期会话被移除并返回空。 */
    public Optional<Session> find(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        Session session = sessions.get(token);
        if (session == null) {
            return Optional.empty();
        }
        if (session.isExpired(clock.instant())) {
            sessions.remove(token, session);
            return Optional.empty();
        }
        return Optional.of(session);
    }

    /** 注销会话，返回被移除的会话。 */
    public Optional<Session> invalidate(String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(sessions.remove(token));
    }

    public Duration ttl() {
        return ttl;
    }

    public int size() {
        return sessions.size();
    }

    private void purgeExpired(Instant now) {
        sessions.entrySet().removeIf(entry -> entry.getValue().isExpired(now));
    }

    private String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
