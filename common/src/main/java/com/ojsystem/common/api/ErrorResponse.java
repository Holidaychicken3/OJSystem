package com.ojsystem.common.api;

import java.time.Instant;

/** 统一错误响应体：{"code":"...","message":"...","timestamp":毫秒}。 */
public record ErrorResponse(String code, String message, long timestamp) {

    public static ErrorResponse of(ErrorCode code) {
        return new ErrorResponse(code.name(), code.defaultMessage(), Instant.now().toEpochMilli());
    }

    public static ErrorResponse of(ErrorCode code, String message) {
        return new ErrorResponse(code.name(), message, Instant.now().toEpochMilli());
    }
}
