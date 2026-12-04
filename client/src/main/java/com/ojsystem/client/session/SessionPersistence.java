package com.ojsystem.client.session;

import com.ojsystem.common.json.Json;
import com.ojsystem.common.json.JsonException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 本地会话持久化，用于客户端关闭后重启仍保持登录（FR-S-01.4）。
 *
 * <p>文件位于用户目录 {@code ~/.ojsystem/session.json}，只保存令牌、过期时间与账号，
 * 不保存密码。读取失败或内容损坏时按“无会话”处理。</p>
 */
public final class SessionPersistence {

    private static final Logger log = Logger.getLogger(SessionPersistence.class.getName());

    private final Path file;

    public SessionPersistence(Path file) {
        this.file = file;
    }

    public static SessionPersistence defaultLocation() {
        return new SessionPersistence(
                Paths.get(System.getProperty("user.home"), ".ojsystem", "session.json"));
    }

    public synchronized Optional<StoredSession> load() {
        if (!Files.isRegularFile(file)) {
            return Optional.empty();
        }
        try {
            String json = Files.readString(file, StandardCharsets.UTF_8);
            StoredSession session = Json.read(json, StoredSession.class);
            if (session.token() == null || session.token().isBlank()
                    || session.expiresAt() <= System.currentTimeMillis()) {
                clear();
                return Optional.empty();
            }
            return Optional.of(session);
        } catch (IOException | JsonException e) {
            log.log(Level.FINE, "读取本地会话失败，按未登录处理", e);
            clear();
            return Optional.empty();
        }
    }

    public synchronized void save(StoredSession session) {
        try {
            Path parent = file.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.writeString(file, Json.write(session), StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.log(Level.WARNING, "写入本地会话失败", e);
        }
    }

    public synchronized void clear() {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            log.log(Level.FINE, "删除本地会话失败", e);
        }
    }

    /** 本地保存的会话信息。 */
    public record StoredSession(String token, long expiresAt, String account) {
    }
}
