package com.ojsystem.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AppInfoTest {

    @Test
    void versionFollowsSemanticVersionPattern() {
        assertTrue(AppInfo.VERSION.matches("\\d+\\.\\d+\\.\\d+"),
                "版本号应为 x.y.z 形式，当前为：" + AppInfo.VERSION);
    }

    @Test
    void healthStatusSerializesToJson() {
        HealthStatus status = HealthStatus.up();

        assertEquals("UP", status.status());
        assertEquals(
                "{\"status\":\"UP\",\"app\":\"OJSystem\",\"version\":\"" + AppInfo.VERSION + "\"}",
                status.toJson());
    }
}
