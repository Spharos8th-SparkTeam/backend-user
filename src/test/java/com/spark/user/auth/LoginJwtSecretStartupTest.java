package com.spark.user.auth;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

class LoginJwtSecretStartupTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(LoginJwtConfig.class);

    @Test
    void malformedSecretFailsStartupWithoutEchoingValue() {
        String malformed = "canary-not-base64!!!";
        runner.withPropertyValues(
                        Hs256LoginAccessToken.SECRET + "=" + malformed,
                        Hs256LoginAccessToken.ISSUER + "=http://user-service.test",
                        Hs256LoginAccessToken.AUDIENCE + "=respark-local")
                .run(context -> {
                    assertThat(context).hasFailed();
                    String failure = String.valueOf(context.getStartupFailure());
                    assertThat(failure).contains("JWT 비밀값 형식이 올바르지 않습니다.");
                    assertThat(failure).doesNotContain(malformed);
                });
    }

    @Test
    void shortSecretFailsStartupWithoutEchoingValue() {
        String shortSecret = Base64.getEncoder().encodeToString(new byte[Hs256Secret.MIN_KEY_BYTES - 1]);
        runner.withPropertyValues(
                        Hs256LoginAccessToken.SECRET + "=" + shortSecret,
                        Hs256LoginAccessToken.ISSUER + "=http://user-service.test",
                        Hs256LoginAccessToken.AUDIENCE + "=respark-local")
                .run(context -> {
                    assertThat(context).hasFailed();
                    String failure = String.valueOf(context.getStartupFailure());
                    assertThat(failure).contains("JWT 비밀값이 너무 짧습니다.");
                    assertThat(failure).doesNotContain(shortSecret);
                });
    }
}
