package com.ojsystem.client.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SessionPersistenceTest {

    @TempDir
    Path tempDir;

    @Test
    void saveThenLoadRestoresSession() {
        SessionPersistence persistence =
                new SessionPersistence(tempDir.resolve("profile").resolve("session.json"));
        SessionPersistence.StoredSession session =
                new SessionPersistence.StoredSession("token-1", System.currentTimeMillis() + 60_000,
                        "2026001");

        persistence.save(session);

        assertTrue(persistence.load().isPresent());
        assertEquals(session, persistence.load().orElseThrow());
    }

    @Test
    void expiredSessionIsDiscarded() {
        SessionPersistence persistence = new SessionPersistence(tempDir.resolve("session.json"));
        persistence.save(new SessionPersistence.StoredSession("token-1",
                System.currentTimeMillis() - 1_000, "2026001"));

        assertTrue(persistence.load().isEmpty());
    }

    @Test
    void corruptFileIsTreatedAsNoSession() throws Exception {
        Path file = tempDir.resolve("session.json");
        Files.writeString(file, "{not-json", StandardCharsets.UTF_8);
        SessionPersistence persistence = new SessionPersistence(file);

        assertTrue(persistence.load().isEmpty());
    }

    @Test
    void clearRemovesFile() {
        SessionPersistence persistence = new SessionPersistence(tempDir.resolve("session.json"));
        persistence.save(new SessionPersistence.StoredSession("token-1",
                System.currentTimeMillis() + 60_000, "2026001"));

        persistence.clear();

        assertTrue(persistence.load().isEmpty());
    }
}
