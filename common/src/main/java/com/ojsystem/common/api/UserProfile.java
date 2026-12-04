package com.ojsystem.common.api;

import com.ojsystem.common.model.User;

/**
 * 对外暴露的用户身份。只含界面需要展示的字段，不含内部编号与口令哈希。
 */
public record UserProfile(String account, String displayName, String role, String className) {

    public static UserProfile from(User user) {
        return new UserProfile(user.account(), user.displayName(), user.role().name(), user.className());
    }
}
