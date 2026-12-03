package com.spark.user.auth;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class Hs256SecretTest {

    @Test
    void acceptsThirtyTwoByteSecret() {
        byte[] raw = new byte[Hs256Secret.MIN_KEY_BYTES];
        Arrays.fill(raw, (byte) 7);
        String encoded = Base64.getEncoder().encodeToString(raw);

        assertThat(Hs256Secret.key(encoded).getEncoded()).containsExactly(raw);
        assertThat(Hs256Secret.key("  " + encoded + "  ").getEncoded()).containsExactly(raw);
    }

    @Test
    void rejectsMalformedAndShortSecretsWithoutEchoingThem() {
        String malformed = "not-base64!!!";
        assertThatThrownBy(() -> Hs256Secret.key(malformed))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("JWT 비밀값 형식이 올바르지 않습니다.")
                .hasNoCause()
                .satisfies(exception -> assertThat(exception.toString()).doesNotContain(malformed));

        assertThatThrownBy(() -> Hs256Secret.key("   "))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("JWT 비밀값 형식이 올바르지 않습니다.")
                .hasNoCause();

        String shortSecret = Base64.getEncoder().encodeToString(new byte[Hs256Secret.MIN_KEY_BYTES - 1]);
        assertThatThrownBy(() -> Hs256Secret.key(shortSecret))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("JWT 비밀값이 너무 짧습니다.")
                .hasNoCause()
                .satisfies(exception -> assertThat(exception.toString()).doesNotContain(shortSecret));
    }
}
