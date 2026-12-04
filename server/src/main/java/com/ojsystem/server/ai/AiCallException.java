package com.ojsystem.server.ai;

/**
 * 模型调用失败。errorCode 取值：AI_NOT_CONFIGURED / AI_UNAVAILABLE / AI_TIMEOUT。
 */
public final class AiCallException extends RuntimeException {

    private final String errorCode;

    public AiCallException(String errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public AiCallException(String errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }

    public String errorCode() {
        return errorCode;
    }
}
