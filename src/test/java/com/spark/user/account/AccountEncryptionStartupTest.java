package com.spark.user.account;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;

class AccountEncryptionStartupTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(AccountNumberCipher.class);

    @Test
    void malformedKeyFailsStartupWithoutEchoingValue() {
        String malformed = "canary-not-base64!!!";
        runner.withPropertyValues(
                        AccountNumberCipher.KEY + "=" + malformed,
                        AccountNumberCipher.KEY_ID + "=" + AccountEncryptionTestSupport.KEY_ID)
                .run(context -> {
                    assertThat(context).hasFailed();
                    String failure = failureText(context.getStartupFailure());
                    assertThat(failure).contains("계좌 암호화 키 형식이 올바르지 않습니다.");
                    assertThat(failure).doesNotContain(malformed);
                });
    }

    @Test
    void blankKeyStartsAndPartialKeyDoesNot() {
        runner.withPropertyValues(AccountNumberCipher.KEY + "=", AccountNumberCipher.KEY_ID + "=")
                .run(context -> assertThat(context).hasNotFailed());

        String encoded = Base64.getEncoder().encodeToString(new byte[AccountNumberCipher.KEY_BYTES]);
        runner.withPropertyValues(AccountNumberCipher.KEY + "=" + encoded)
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(failureText(context.getStartupFailure()))
                            .contains("계좌 암호화 키 식별자가 올바르지 않습니다.")
                            .doesNotContain(encoded);
                });
    }

    private static String failureText(Throwable failure) {
        StringBuilder builder = new StringBuilder();
        Throwable current = failure;
        while (current != null) {
            if (current.getMessage() != null) {
                builder.append(current.getMessage()).append('\n');
            }
            current = current.getCause();
        }
        return builder.toString();
    }
}
