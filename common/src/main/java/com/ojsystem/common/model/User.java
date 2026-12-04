package com.ojsystem.common.model;

import java.time.Instant;

/**
 * 用户。对应表 app_user。
 *
 * @param id          主键；新建时为 null
 * @param account     学号或工号，登录名
 * @param displayName 姓名
 * @param passwordHash 口令哈希，禁止存明文
 * @param role        角色
 * @param className   班级；教师与管理员可为 null
 * @param enabled     是否启用
 */
public record User(
        Long id,
        String account,
        String displayName,
        String passwordHash,
        Role role,
        String className,
        boolean enabled,
        Instant createdAt,
        Instant updatedAt) {
}
