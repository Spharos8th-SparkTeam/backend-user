package com.spark.user.account;

import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;

// JDK AES-GCM이다. 호출마다 nonce를 새로 만들고 암호문 앞에 붙인다. 키 바이트는 응답과 로그에 남기지 않는다.
@Component
public class AccountNumberCipher {

    public static final String KEY = "ACCOUNT_ENCRYPTION_KEY_BASE64";
    public static final String KEY_ID = "ACCOUNT_ENCRYPTION_KEY_ID";
    public static final int KEY_BYTES = 32;

    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int CIPHER_COLUMN_LENGTH = 512;
    private static final String TRANSFORMATION = "AES/GCM/NoPadding";

    private final Environment environment;
    private final SecureRandom secureRandom = new SecureRandom();

    public AccountNumberCipher(Environment environment) {
        this.environment = environment;
        validateWhenConfigured();
    }

    public EncryptedAccountNumber encrypt(String accountNumber) {
        if (accountNumber == null || accountNumber.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        byte[] plain = accountNumber.getBytes(StandardCharsets.UTF_8);
        byte[] nonce = new byte[NONCE_BYTES];
        secureRandom.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, secretKey(), new GCMParameterSpec(TAG_BITS, nonce));
            byte[] body = cipher.doFinal(plain);
            byte[] packed = new byte[nonce.length + body.length];
            System.arraycopy(nonce, 0, packed, 0, nonce.length);
            System.arraycopy(body, 0, packed, nonce.length, body.length);
            String encoded = Base64.getEncoder().encodeToString(packed);
            if (encoded.length() > CIPHER_COLUMN_LENGTH) {
                throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
            }
            return new EncryptedAccountNumber(encoded, keyId());
        } catch (BusinessException | IllegalStateException exception) {
            throw exception;
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("계좌번호를 암호화하지 못했습니다.");
        } finally {
            Arrays.fill(plain, (byte) 0);
            Arrays.fill(nonce, (byte) 0);
        }
    }

    // 응답 경로에서는 호출하지 않는다. 저장값이 평문이 아닌지만 테스트에서 확인한다.
    String decrypt(String cipherText) {
        byte[] packed = Base64.getDecoder().decode(cipherText);
        if (packed.length <= NONCE_BYTES) {
            throw new IllegalStateException("계좌 암호문을 읽지 못했습니다.");
        }
        byte[] nonce = Arrays.copyOfRange(packed, 0, NONCE_BYTES);
        byte[] body = Arrays.copyOfRange(packed, NONCE_BYTES, packed.length);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), new GCMParameterSpec(TAG_BITS, nonce));
            byte[] plain = cipher.doFinal(body);
            try {
                return new String(plain, StandardCharsets.UTF_8);
            } finally {
                Arrays.fill(plain, (byte) 0);
            }
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("계좌 암호문을 읽지 못했습니다.");
        } finally {
            Arrays.fill(nonce, (byte) 0);
            Arrays.fill(body, (byte) 0);
        }
    }

    private void validateWhenConfigured() {
        String key = environment.getProperty(KEY);
        String keyId = environment.getProperty(KEY_ID);
        boolean keyPresent = key != null && !key.isBlank();
        boolean idPresent = keyId != null && !keyId.isBlank();
        if (!keyPresent && !idPresent) {
            return;
        }
        secretKey();
        keyId();
    }

    private SecretKey secretKey() {
        byte[] decoded = decodeKey(environment.getProperty(KEY));
        try {
            if (decoded.length != KEY_BYTES) {
                throw new IllegalStateException("계좌 암호화 키 형식이 올바르지 않습니다.");
            }
            return new SecretKeySpec(decoded.clone(), "AES");
        } finally {
            Arrays.fill(decoded, (byte) 0);
        }
    }

    private String keyId() {
        String keyId = environment.getProperty(KEY_ID);
        if (keyId == null || keyId.isBlank() || keyId.trim().length() > 64) {
            throw new IllegalStateException("계좌 암호화 키 식별자가 올바르지 않습니다.");
        }
        return keyId.trim();
    }

    private static byte[] decodeKey(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("계좌 암호화 키 형식이 올바르지 않습니다.");
        }
        try {
            return Base64.getDecoder().decode(value.trim());
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("계좌 암호화 키 형식이 올바르지 않습니다.");
        }
    }
}
