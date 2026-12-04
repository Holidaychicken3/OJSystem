package com.ojsystem.common.api;

import java.util.List;

/** 讲题队列响应。threshold 固定为 0.30（Q-14）。 */
public record TalkQueueResponse(double threshold, List<TalkQueueItem> items) {
}
