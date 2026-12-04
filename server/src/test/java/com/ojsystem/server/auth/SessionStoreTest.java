package com.ojsystem.server.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.User;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class SessionStoreTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-03T00:00:00Z"));
    private final SessionStore store = new SessionStore(Duration.ofMinutes(30), clock);

    @Test
    void createdSessionCanBeFoundAndInvalidated() {
        User user = new User(7L, "2026001", "张三", "hash", Role.STUDENT, "计科2401", true,
                null, null);
        Session session = store.create(user);

        assertTrue(session.token().length() >= 32);
        assertTrue(store.find(session.token()).isPresent());
        assertEquals(7L, store.find(session.token()).orElseThrow().userId());

        store.invalidate(session.token());
        assertFalse(store.find(session.token()).isPresent());
        assertEquals(0, store.size());
    }

    @Test
    void expiredSessionIsRemovedOnAccess() {
        User user = new User(7L, "2026001", "张三", "hash", Role.STUDENT, "计科2401", true,
                null, null);
        Session session = store.create(user);

        clock.advance(Duration.ofMinutes(30));

        assertFalse(store.find(session.token()).isPresent());
        assertEquals(0, store.size());
    }

    private static final class MutableClock extends Clock {

        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
