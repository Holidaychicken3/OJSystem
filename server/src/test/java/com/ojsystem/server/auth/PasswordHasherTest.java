package com.ojsystem.server.auth;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PasswordHasherTest {

    private final PasswordHasher hasher = new PasswordHasher(1_000);

    @Test
    void hashThenVerifySucceeds() {
        String encoded = hasher.hash("P@ssw0rd!".toCharArray());

        assertTrue(hasher.verify("P@ssw0rd!".toCharArray(), encoded));
        assertFalse(hasher.verify("wrong".toCharArray(), encoded));
    }

    @Test
    void samePasswordProducesDifferentHashes() {
        String first = hasher.hash("same-password".toCharArray());
        String second = hasher.hash("same-password".toCharArray());

        assertNotEquals(first, second, "随机盐应保证同一口令的哈希不同");
        assertTrue(hasher.verify("same-password".toCharArray(), first));
        assertTrue(hasher.verify("same-password".toCharArray(), second));
    }

    @Test
    void malformedStoredHashIsRejected() {
        assertFalse(hasher.verify("x".toCharArray(), null));
        assertFalse(hasher.verify("x".toCharArray(), "plain-text"));
        assertFalse(hasher.verify("x".toCharArray(), "pbkdf2_sha256$abc$salt$hash"));
        assertFalse(hasher.verify("x".toCharArray(), "bcrypt$1000$salt$hash"));
    }

    @Test
    void dummyVerificationNeverMatchesRealPassword() {
        assertFalse(hasher.verifyDummy("P@ssw0rd!".toCharArray()));
    }
}
