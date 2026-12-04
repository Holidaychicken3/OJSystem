package com.ojsystem.common.api;

/** 导入文件：name 必须是 case<n>.in / case<n>.out，contentBase64 为原始字节。 */
public record CaseFilePayload(String name, String contentBase64) {
}
