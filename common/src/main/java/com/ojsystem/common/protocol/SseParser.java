package com.ojsystem.common.protocol;

import com.ojsystem.common.json.Json;
import com.ojsystem.common.json.JsonException;
import java.util.Map;
import java.util.Optional;

/**
 * SSE 行解析器：把 {@code id}/{@code event}/{@code data} 帧转换为 {@link ServerEvent}。
 *
 * <p>以空行作为帧结束；注释行（以 {@code :} 开头）视为心跳。未知或损坏的
 * data 会被忽略，不抛异常（FR-C-04.5、NFR-COMP-03.2）。</p>
 */
public final class SseParser {

    private final StringBuilder data = new StringBuilder();
    private long pendingId;
    private boolean hasPendingId;
    private String eventName;

    /** 输入一行；返回完整事件（若该行结束了一个帧）。 */
    public Optional<ServerEvent> feed(String rawLine) {
        String line = rawLine == null ? "" : rawLine;
        if (line.isEmpty()) {
            return dispatch();
        }
        if (line.startsWith(":")) {
            return Optional.empty();
        }
        int colon = line.indexOf(':');
        String field = colon < 0 ? line : line.substring(0, colon);
        String value = colon < 0 ? "" : line.substring(colon + 1);
        if (value.startsWith(" ")) {
            value = value.substring(1);
        }
        switch (field) {
            case "id" -> {
                try {
                    pendingId = Long.parseLong(value.trim());
                    hasPendingId = pendingId > 0;
                } catch (NumberFormatException e) {
                    hasPendingId = false;
                }
            }
            case "event" -> eventName = value.trim();
            case "data" -> {
                if (data.length() > 0) {
                    data.append('\n');
                }
                data.append(value);
            }
            default -> {
                // retry 等字段暂不处理
            }
        }
        return Optional.empty();
    }

    private Optional<ServerEvent> dispatch() {
        String payload = data.toString();
        data.setLength(0);
        String name = eventName;
        eventName = null;
        long frameId = hasPendingId ? pendingId : 0;
        pendingId = 0;
        hasPendingId = false;

        if (payload.isEmpty()) {
            return Optional.empty();
        }
        try {
            ServerEvent event = Json.read(payload, ServerEvent.class);
            String type = event.type() == null || event.type().isBlank() ? name : event.type();
            if (type == null || type.isBlank()) {
                return Optional.empty();
            }
            long id = event.id() > 0 ? event.id() : frameId;
            return Optional.of(new ServerEvent(id, type, event.timestamp(),
                    event.data() == null ? Map.of() : event.data()));
        } catch (JsonException e) {
            return Optional.empty();
        }
    }
}
