package com.ojsystem.client.student;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 草稿存储：保存、读取、覆盖与账号隔离。 */
class DraftStoreTest {

    @TempDir
    Path temp;

    @Test
    void savesAndLoadsDraft() {
        DraftStore store = new DraftStore(temp.resolve("S1"));
        assertEquals("", store.load(7));
        store.save(7, "public class Main {}");
        assertEquals("public class Main {}", store.load(7));
        store.save(7, "class Second {}");
        assertEquals("class Second {}", store.load(7));
        assertTrue(Files.exists(store.file(7)));
    }

    @Test
    void accountsAreIsolated() {
        DraftStore first = new DraftStore(temp.resolve("S1"));
        DraftStore second = new DraftStore(temp.resolve("S2"));
        first.save(1, "first");
        second.save(1, "second");
        assertEquals("first", first.load(1));
        assertEquals("second", second.load(1));
        assertFalse(first.file(1).equals(second.file(1)));
    }

    @Test
    void defaultLocationUsesSafeAccountSegment() {
        DraftStore store = DraftStore.defaultLocation("2026/001");
        assertTrue(store.file(3).toString().contains("2026_001"));
        assertTrue(store.file(3).getFileName().toString().equals("3.java"));
    }
}
