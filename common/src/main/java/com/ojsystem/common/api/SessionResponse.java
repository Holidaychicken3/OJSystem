package com.ojsystem.common.api;

/** 会话校验响应，用于客户端启动时恢复登录状态（FR-S-01.4）。 */
public record SessionResponse(long expiresAt, UserProfile user) {
}
