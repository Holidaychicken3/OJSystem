package com.ojsystem.common.api;

/** 发布请求：必须显式确认数据与参考解正确。 */
public record PublishRequest(boolean confirmed) {
}
