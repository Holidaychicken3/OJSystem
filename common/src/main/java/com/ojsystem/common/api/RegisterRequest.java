package com.ojsystem.common.api;

/** 注册请求体：用户类型、学号/工号、班级与密码。 */
public record RegisterRequest(String role, String account, String className, String password) {
}
