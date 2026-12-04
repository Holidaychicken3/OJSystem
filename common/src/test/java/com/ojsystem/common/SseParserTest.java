package com.ojsystem.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.protocol.ServerEvent;
import com.ojsystem.common.protocol.SseParser;
import org.junit.jupiter.api.Test;

class SseParserTest {

    @Test
    void parsesIdEventAndData() {
        SseParser parser = new SseParser();

        assertTrue(parser.feed("id: 7").isEmpty());
        assertTrue(parser.feed("event: SYSTEM_NOTICE").isEmpty());
        assertTrue(parser.feed(
                "data: {\"id\":7,\"type\":\"SYSTEM_NOTICE\",\"timestamp\":1,").isEmpty());
        assertTrue(parser.feed("data: \"data\":{\"k\":\"v\"}}").isEmpty());

        ServerEvent event = parser.feed("").orElseThrow();
        assertEquals(7, event.id());
        assertEquals(ServerEvent.SYSTEM_NOTICE, event.type());
        assertEquals("v", event.data().get("k"));
    }

    @Test
    void heartbeatFrameCarriesNoId() {
        SseParser parser = new SseParser();
        parser.feed("event: HEARTBEAT");
        parser.feed("data: {\"type\":\"HEARTBEAT\",\"timestamp\":100}");

        ServerEvent event = parser.feed("").orElseThrow();
        assertEquals(0, event.id());
        assertEquals(ServerEvent.HEARTBEAT, event.type());
    }

    @Test
    void commentLineIsIgnored() {
        SseParser parser = new SseParser();

        assertTrue(parser.feed(": keep-alive").isEmpty());
        assertTrue(parser.feed("").isEmpty());
    }

    @Test
    void malformedDataIsIgnoredWithoutThrowing() {
        SseParser parser = new SseParser();
        parser.feed("event: UNKNOWN");
        parser.feed("data: {broken");

        assertTrue(parser.feed("").isEmpty());
    }

    @Test
    void fallsBackToEventNameWhenTypeMissing() {
        SseParser parser = new SseParser();
        parser.feed("event: CUSTOM");
        parser.feed("data: {\"timestamp\":5}");

        ServerEvent event = parser.feed("").orElseThrow();
        assertEquals("CUSTOM", event.type());
    }
}
