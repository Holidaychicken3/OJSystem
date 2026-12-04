package com.ojsystem.client.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ThemeTest {

    @AfterEach
    void reset() {
        Theme.apply(false);
    }

    @Test
    void appliesDarkPalette() {
        Theme.apply(true);
        assertTrue(Theme.isDark());
        assertEquals("#0B1220", Theme.BACKGROUND);
        assertEquals("#E2E8F0", Theme.TEXT_PRIMARY);
        assertEquals("#0B1220", Theme.CODE_BG);
    }

    @Test
    void restoresLightPalette() {
        Theme.apply(false);
        assertFalse(Theme.isDark());
        assertEquals("#F8FAFC", Theme.BACKGROUND);
        assertEquals("#FFFFFF", Theme.SURFACE);
    }
}
