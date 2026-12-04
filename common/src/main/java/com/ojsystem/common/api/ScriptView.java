package com.ojsystem.common.api;

/** 已上传脚本的元数据视图。 */
public record ScriptView(String role, String fileName, Integer sizeBytes, String sha256) {
}
