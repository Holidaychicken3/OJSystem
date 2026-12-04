package com.ojsystem.common.api;

/** 提交成功响应：提交编号与入队后的状态。 */
public record SubmitResponse(long submissionId, String status) {
}
