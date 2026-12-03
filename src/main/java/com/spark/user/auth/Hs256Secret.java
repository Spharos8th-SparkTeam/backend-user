package com.spark.user.auth;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;

import java.util.Arrays;
import java.util.Base64;

final class Hs256Secret {

    static final int MIN_KEY_BYTES = 32;

    private Hs256Secret() {
    }

    static SecretKey key(String value) {
        byte[] decoded = decode(value);
        try {
            if (decoded.length < MIN_KEY_BYTES) {
                throw new IllegalStateException("JWT 비밀값이 너무 짧습니다.");
            }
            return new SecretKeySpec(decoded, "HmacSHA256");
        } finally {
            Arrays.fill(decoded, (byte) 0);
        }
    }

    private static byte[] decode(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("JWT 비밀값 형식이 올바르지 않습니다.");
        }
        try {
            return Base64.getDecoder().decode(value.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("JWT 비밀값 형식이 올바르지 않습니다.");
        }
    }
}
