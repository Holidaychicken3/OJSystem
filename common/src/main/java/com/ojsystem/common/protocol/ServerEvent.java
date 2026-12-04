package com.ojsystem.common.protocol;

import java.util.Map;

/**
 * SSE 事件载荷。
 *
 * <p>{@code id} 由服务端全局递增分配；心跳与控制事件不带序号（id=0），
 * 避免心跳推进客户端的 Last-Event-ID 而漏掉数据事件。</p>
 *
 * @param id        事件序号，0 表示无序号
 * @param type      事件类型，未知类型由客户端忽略并记录日志
 * @param timestamp 服务端产生时间（epoch 毫秒）
 * @param data      事件数据，可为空 Map
 */
public record ServerEvent(long id, String type, long timestamp, Map<String, Object> data) {

    /** 心跳事件。 */
    public static final String HEARTBEAT = "HEARTBEAT";
    /** 系统提示事件，S3 用于验证推送链路。 */
    public static final String SYSTEM_NOTICE = "SYSTEM_NOTICE";
    /** 判题状态变化，data 含 submissionId/problemId/status/updatedAt（S6）。 */
    public static final String SUBMISSION_STATUS = "SUBMISSION_STATUS";
    /** 会话失效，客户端收到后应清除本地会话并回到登录页。 */
    public static final String SESSION_EXPIRED = "SESSION_EXPIRED";
    /** 序号缺口超出补发窗口，客户端应重新拉取最新状态。 */
    public static final String RESYNC_REQUIRED = "RESYNC_REQUIRED";

    public ServerEvent {
        data = data == null ? Map.of() : Map.copyOf(data);
    }

    public boolean hasId() {
        return id > 0;
    }

    public static ServerEvent heartbeat(long timestamp) {
        return new ServerEvent(0, HEARTBEAT, timestamp, Map.of());
    }

    public static ServerEvent control(String type, long timestamp, Map<String, Object> data) {
        return new ServerEvent(0, type, timestamp, data);
    }
}
