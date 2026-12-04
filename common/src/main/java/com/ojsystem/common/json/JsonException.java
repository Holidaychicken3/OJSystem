package com.ojsystem.common.json;

/** JSON 读写失败。 */
public final class JsonException extends RuntimeException {

    public JsonException(String message, Throwable cause) {
        super(message, cause);
    }
}
