package com.ojsystem.server.auth;

import com.ojsystem.common.api.UserProfile;
import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.User;
import java.time.Instant;

/**
 * 服务端内存会话。
 *
 * @param token       随机令牌，仅下发给客户端，不写日志与审计
 * @param userId      内部用户编号
 * @param profile     对外身份
 * @param role        角色
 * @param createdAt   创建时间
 * @param expiresAt   过期时间
 */
public record Session(
        String token,
        long userId,
        UserProfile profile,
        Role role,
        Instant createdAt,
        Instant expiresAt) {

    public static Session create(String token, User user, Instant createdAt, Instant expiresAt) {
        return new Session(token, user.id(), UserProfile.from(user), user.role(), createdAt, expiresAt);
    }

    public boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt);
    }
}
