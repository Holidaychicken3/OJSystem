package com.ojsystem.common.model;

/**
 * 脚本元数据。源码正文保存在 problem_version 对应列，这里只记录可展示的信息。
 *
 * @param sizeBytes 源码 UTF-8 字节数
 */
public record ScriptInfo(String fileName, Integer sizeBytes, String sha256) {
}
