package com.spark.user.account;

import org.springframework.test.context.DynamicPropertyRegistry;

import java.security.SecureRandom;
import java.util.Base64;

public final class AccountEncryptionTestSupport {

    public static final String KEY_ID = "local-test";

    private static final byte[] KEY = randomKey();

    private AccountEncryptionTestSupport() {
    }

    public static void register(DynamicPropertyRegistry registry) {
        registry.add(AccountNumberCipher.KEY, AccountEncryptionTestSupport::keyBase64);
        registry.add(AccountNumberCipher.KEY_ID, () -> KEY_ID);
    }

    private static String keyBase64() {
        return Base64.getEncoder().encodeToString(KEY);
    }

    private static byte[] randomKey() {
        byte[] key = new byte[AccountNumberCipher.KEY_BYTES];
        new SecureRandom().nextBytes(key);
        return key;
    }
}
