package com.ojsystem.common.api;

/** 无载荷的成功响应。 */
public record OkResponse(boolean ok) {

    public static OkResponse yes() {
        return new OkResponse(true);
    }
}
