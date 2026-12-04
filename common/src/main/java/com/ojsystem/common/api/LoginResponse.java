package com.ojsystem.common.api;

/**
 * 登录成功响应。
 *
 * @param token     会话令牌
 * @param expiresAt 会话过期时间（epoch 毫秒）
 * @param user      用户身份
 */
public record LoginResponse(String token, long expiresAt, UserProfile user) {
}
