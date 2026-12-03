package com.spark.user.account;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.mock.env.MockEnvironment;

import java.util.Arrays;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountNumberCipherTest {

    private static final String ACCOUNT_NUMBER = "123-456-7890";

    @Test
    void encryptsWithNewNonceAndRoundTrips() {
        AccountNumberCipher cipher = configured();
        EncryptedAccountNumber first = cipher.encrypt(ACCOUNT_NUMBER);
        EncryptedAccountNumber second = cipher.encrypt(ACCOUNT_NUMBER);

        assertThat(first.cipherText()).isNotEqualTo(second.cipherText());
        assertThat(first.cipherText()).doesNotContain(ACCOUNT_NUMBER);
        assertThat(second.cipherText()).doesNotContain(ACCOUNT_NUMBER);
        assertThat(first.keyId()).isEqualTo(AccountEncryptionTestSupport.KEY_ID);
        assertThat(nonce(first.cipherText())).isNotEqualTo(nonce(second.cipherText()));
        assertThat(cipher.decrypt(first.cipherText())).isEqualTo(ACCOUNT_NUMBER);
        assertThat(cipher.decrypt(second.cipherText())).isEqualTo(ACCOUNT_NUMBER);
    }

    @Test
    void missingOrForeignKeyDoesNotEncrypt() {
        AccountNumberCipher blank = new AccountNumberCipher(new MockEnvironment()
                .withProperty("JWT_SECRET_BASE64", Base64.getEncoder().encodeToString(new byte[32])));
        assertThatThrownBy(() -> blank.encrypt(ACCOUNT_NUMBER))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("계좌 암호화 키");

        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);
        assertThatThrownBy(() -> new AccountNumberCipher(new MockEnvironment()
                        .withProperty(AccountNumberCipher.KEY, shortKey)
                        .withProperty(AccountNumberCipher.KEY_ID, AccountEncryptionTestSupport.KEY_ID)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("계좌 암호화 키 형식이 올바르지 않습니다.");
    }

    private static AccountNumberCipher configured() {
        return new AccountNumberCipher(new MockEnvironment()
                .withProperty(AccountNumberCipher.KEY, Base64.getEncoder().encodeToString(new byte[32]))
                .withProperty(AccountNumberCipher.KEY_ID, AccountEncryptionTestSupport.KEY_ID));
    }

    private static byte[] nonce(String cipherText) {
        byte[] packed = Base64.getDecoder().decode(cipherText);
        return Arrays.copyOf(packed, 12);
    }
}
