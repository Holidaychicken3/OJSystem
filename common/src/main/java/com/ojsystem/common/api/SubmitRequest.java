package com.ojsystem.common.api;

/** 提交请求：题目编号 + Java 源码（单文件，不含 package）。 */
public record SubmitRequest(long problemId, String code) {
}
