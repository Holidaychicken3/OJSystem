package com.ojsystem.server.auth;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.security.spec.InvalidKeySpecException;
import java.util.Arrays;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 口令哈希（PBKDF2-HMAC-SHA256）。
 *
 * <p>存储格式：{@code pbkdf2_sha256$迭代次数$盐(Base64URL)$哈希(Base64URL)}。
 * 校验使用 {@link MessageDigest#isEqual(byte[], byte[])} 做常数时间比较。</p>
 */
public final class PasswordHasher {

    private static final Logger log = LoggerFactory.getLogger(PasswordHasher.class);
    private static final String ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final String PREFIX = "pbkdf2_sha256";
    private static final int DEFAULT_ITERATIONS = 120_000;
    private static final int SALT_BYTES = 16;
    private static final int KEY_BITS = 256;

    private final int iterations;
    private final SecureRandom random = new SecureRandom();
    private final String dummyHash;

    public PasswordHasher() {
        this(DEFAULT_ITERATIONS);
    }

    /**
     * @param iterations 迭代次数；测试可传入较小值以缩短耗时，生产不得低于 100000
     */
    public PasswordHasher(int iterations) {
        if (iterations <= 0) {
            throw new IllegalArgumentException("迭代次数必须为正数");
        }
        this.iterations = iterations;
        // 账号不存在时也执行一次同等开销的校验，避免通过响应时间枚举账号
        this.dummyHash = hash("dummy-password".toCharArray());
    }

    public String hash(char[] rawPassword) {
        byte[] salt = new byte[SALT_BYTES];
        random.nextBytes(salt);
        byte[] hash = derive(rawPassword, salt, iterations);
        Base64.Encoder encoder = Base64.getUrlEncoder().withoutPadding();
        return PREFIX + "$" + iterations + "$" + encoder.encodeToString(salt) + "$"
                + encoder.encodeToString(hash);
    }

    /**
     * 校验口令。存储格式非法或算法不可用时返回 false，不抛出异常。
     */
    public boolean verify(char[] rawPassword, String encoded) {
        if (encoded == null) {
            return false;
        }
        String[] parts = encoded.split("\\$");
        if (parts.length != 4 || !PREFIX.equals(parts[0])) {
            return false;
        }
        try {
            int storedIterations = Integer.parseInt(parts[1]);
            byte[] salt = Base64.getUrlDecoder().decode(parts[2]);
            byte[] expected = Base64.getUrlDecoder().decode(parts[3]);
            byte[] actual = derive(rawPassword, salt, storedIterations);
            return MessageDigest.isEqual(expected, actual);
        } catch (IllegalArgumentException e) {
            log.warn("Password hash format is invalid");
            return false;
        }
    }

    /** 账号不存在时调用，消耗与真实校验相同的时间。 */
    public boolean verifyDummy(char[] rawPassword) {
        return verify(rawPassword, dummyHash);
    }

    private static byte[] derive(char[] rawPassword, byte[] salt, int iterations) {
        char[] secret = rawPassword.clone();
        PBEKeySpec spec = new PBEKeySpec(secret, salt, iterations, KEY_BITS);
        try {
            return SecretKeyFactory.getInstance(ALGORITHM).generateSecret(spec).getEncoded();
        } catch (NoSuchAlgorithmException | InvalidKeySpecException e) {
            throw new IllegalStateException("当前 JDK 不支持 " + ALGORITHM, e);
        } finally {
            Arrays.fill(secret, '\0');
            spec.clearPassword();
        }
    }
}
