package com.ojsystem.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.api.LoginRequest;
import com.ojsystem.common.api.LoginResponse;
import com.ojsystem.common.api.UserProfile;
import com.ojsystem.common.json.Json;
import com.ojsystem.common.protocol.ServerEvent;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JsonTest {

    @Test
    void loginResponseRoundTripKeepsChineseAndSpecialCharacters() {
        LoginResponse source = new LoginResponse("tok+/=", 1_700_000_000_000L,
                new UserProfile("2026001", "张三 \"同学\"", "STUDENT", "计科2401"));

        LoginResponse decoded = Json.read(Json.write(source), LoginResponse.class);

        assertEquals(source, decoded);
    }

    @Test
    void unknownFieldsAreIgnored() {
        LoginRequest request = Json.read(
                "{\"account\":\"2026001\",\"password\":\"p@ss\",\"from\":\"new-client\"}",
                LoginRequest.class);

        assertEquals("2026001", request.account());
        assertEquals("p@ss", request.password());
    }

    @Test
    void serverEventRoundTrip() {
        ServerEvent event = new ServerEvent(42, ServerEvent.SYSTEM_NOTICE, 1_700_000_000_000L,
                Map.of("message", "测试"));

        ServerEvent decoded = Json.read(Json.write(event), ServerEvent.class);

        assertEquals(event, decoded);
    }

    @Test
    void heartbeatHasNoId() {
        assertTrue(ServerEvent.heartbeat(123L).id() == 0);
    }
}
