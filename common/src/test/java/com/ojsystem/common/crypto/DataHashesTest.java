package com.ojsystem.common.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ojsystem.common.model.DataSourceType;
import com.ojsystem.common.model.TestCase;
import java.util.List;
import org.junit.jupiter.api.Test;

class DataHashesTest {

    private static TestCase testCase(int no, String input, String output) {
        return new TestCase(null, 0L, no, input, output, DataSourceType.IMPORTED,
                DataHashes.sha256Hex(input), DataHashes.sha256Hex(output));
    }

    @Test
    void sha256MatchesKnownValue() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                DataHashes.sha256Hex("abc"));
    }

    @Test
    void aggregateIsStableAndOrderIndependent() {
        List<TestCase> first = List.of(testCase(1, "1 2", "3"), testCase(2, "4 5", "9"));
        List<TestCase> second = List.of(testCase(2, "4 5", "9"), testCase(1, "1 2", "3"));
        assertEquals(DataHashes.aggregate(first), DataHashes.aggregate(second));
        assertTrue(DataHashes.isSha256(DataHashes.aggregate(first)));
    }

    @Test
    void aggregateChangesWhenExpectedOutputChanges() {
        String original = DataHashes.aggregate(List.of(testCase(1, "1 2", "3")));
        String tampered = DataHashes.aggregate(List.of(testCase(1, "1 2", "4")));
        assertNotEquals(original, tampered);
    }

    @Test
    void placeholderHashIsNotAcceptedAsSha256() {
        assertNotEquals(true, DataHashes.isSha256("hash-data"));
    }
}
