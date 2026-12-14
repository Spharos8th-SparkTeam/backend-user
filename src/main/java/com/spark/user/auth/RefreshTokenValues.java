package com.spark.user.auth;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

// 원문은 응답 헤더로만 나가고, 저장소에는 해시만 남긴다.
public final class RefreshTokenValues {

    private static final int TOKEN_BYTES = 32;

    private static final SecureRandom RANDOM = new SecureRandom();

    private RefreshTokenValues() {
    }

    public static String newToken() {
        byte[] bytes = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static String hash(String refreshToken) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(refreshToken.getBytes(StandardCharsets.UTF_8));
            StringBuilder encoded = new StringBuilder(digest.length * 2);
            for (byte value : digest) {
                encoded.append(Character.forDigit((value >> 4) & 0xF, 16));
                encoded.append(Character.forDigit(value & 0xF, 16));
            }
            return encoded.toString();
        } catch (Exception exception) {
            throw new IllegalStateException("리프레시 토큰 해시를 만들지 못했습니다.", exception);
        }
    }
}
