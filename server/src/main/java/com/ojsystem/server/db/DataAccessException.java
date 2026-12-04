package com.ojsystem.server.db;

/** 数据访问异常。把受检的 SQLException 统一转换为运行时异常。 */
public final class DataAccessException extends RuntimeException {

    public DataAccessException(String message, Throwable cause) {
        super(message, cause);
    }
}
