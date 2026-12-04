package com.ojsystem.common.api;

/** 单个脚本上传体。contentBase64 为源码 UTF-8 字节的 Base64。 */
public record ScriptPayload(String fileName, String contentBase64) {
}
