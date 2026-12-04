package com.ojsystem.client.net;

/**
 * 客户端请求失败。{@link Kind} 必须区分“凭据错误”与“服务不可用”，
 * 以便界面给出不同提示（FR-S-01.2、FR-S-12.5）。
 */
public final class ClientException extends Exception {

    public enum Kind {
        BAD_CREDENTIALS,
        ACCOUNT_DISABLED,
        UNAUTHORIZED,
        FORBIDDEN,
        UNAVAILABLE,
        SERVER_ERROR,
        PROTOCOL
    }

    private final Kind kind;
    private final int httpStatus;
    private final String code;

    public ClientException(Kind kind, int httpStatus, String code, String message) {
        super(message);
        this.kind = kind;
        this.httpStatus = httpStatus;
        this.code = code;
    }

    public static ClientException unavailable(String message, Throwable cause) {
        ClientException exception = new ClientException(Kind.UNAVAILABLE, -1, "", message);
        exception.initCause(cause);
        return exception;
    }

    public Kind kind() {
        return kind;
    }

    public int httpStatus() {
        return httpStatus;
    }

    public String code() {
        return code;
    }

    /** 面向用户的提示文案。 */
    public String userMessage() {
        return switch (kind) {
            case BAD_CREDENTIALS -> "学号或密码错误";
            case ACCOUNT_DISABLED -> "账号已被禁用，请联系管理员";
            case UNAUTHORIZED -> "登录已失效，请重新登录";
            case FORBIDDEN -> "无权执行该操作";
            case UNAVAILABLE -> "无法连接服务端，请检查服务地址与服务是否已启动";
            case SERVER_ERROR -> "服务异常，请稍后重试";
            case PROTOCOL -> "客户端与服务端版本不匹配，请升级客户端";
        };
    }
}
