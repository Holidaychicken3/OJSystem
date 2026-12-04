package com.ojsystem.server.sse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.model.Role;
import com.ojsystem.common.model.User;
import com.ojsystem.common.protocol.ServerEvent;
import com.ojsystem.server.auth.Session;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;

class EventHubTest {

    private final EventHub hub = new EventHub(Clock.systemUTC());

    @Test
    void publishAssignsIncreasingIdsAndDeliversToSubscriber() throws Exception {
        Session session = session(7L);
        EventHub.Subscription subscription = hub.subscribe(session, 0);

        ServerEvent first = hub.publish(7L, ServerEvent.SYSTEM_NOTICE, Map.of("n", 1));
        ServerEvent second = hub.publish(7L, ServerEvent.SYSTEM_NOTICE, Map.of("n", 2));

        assertEquals(first.id() + 1, second.id());
        assertEquals(first.id(), subscription.poll(1_000).id());
        assertEquals(second.id(), subscription.poll(1_000).id());
    }

    @Test
    void lastEventIdReplaysMissedEvents() throws Exception {
        Session session = session(7L);
        ServerEvent first = hub.publish(7L, ServerEvent.SYSTEM_NOTICE, Map.of("n", 1));
        hub.publish(7L, ServerEvent.SYSTEM_NOTICE, Map.of("n", 2));

        EventHub.Subscription subscription = hub.subscribe(session, first.id());

        ServerEvent replayed = subscription.poll(1_000);
        assertEquals(2, replayed.data().get("n"));
    }

    @Test
    void gapBeyondHistoryRequestsResync() throws Exception {
        EventHub small = new EventHub(Clock.systemUTC(), 2, 16);
        Session session = session(7L);
        ServerEvent first = small.publish(7L, ServerEvent.SYSTEM_NOTICE, Map.of("n", 1));
        small.publish(7L, ServerEvent.SYSTEM_NOTICE, Map.of("n", 2));
        small.publish(7L, ServerEvent.SYSTEM_NOTICE, Map.of("n", 3));
        small.publish(7L, ServerEvent.SYSTEM_NOTICE, Map.of("n", 4));

        EventHub.Subscription subscription = small.subscribe(session, first.id());

        assertEquals(ServerEvent.RESYNC_REQUIRED, subscription.poll(1_000).type());
    }

    @Test
    void closeTokenWakesAndClosesSubscription() throws Exception {
        Session session = session(7L);
        EventHub.Subscription subscription = hub.subscribe(session, 0);

        hub.closeToken(session.token());

        ServerEvent wakeup = subscription.poll(1_000);
        assertEquals(EventHub.Subscription.CLOSED_TYPE, wakeup.type());
        assertTrue(subscription.isClosed());
        hub.unsubscribe(subscription);
        assertEquals(0, hub.subscriptionCount());
    }

    private static Session session(long userId) {
        return new Session("token-" + userId, userId, null, Role.STUDENT,
                Instant.now(), Instant.now().plusSeconds(600));
    }
}
