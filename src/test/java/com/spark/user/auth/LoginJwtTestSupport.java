package com.spark.user.auth;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.web.servlet.MvcResult;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.interfaces.RSAPrivateKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

public final class LoginJwtTestSupport {

    static final String ISSUER = "http://user-service.test";
    static final String AUDIENCE = "respark-local";

    private static final byte[] SECRET = randomBytes();
    private static final byte[] OTHER_SECRET = otherSecret();
    private static final KeyPair RSA_KEYS = generateRsa();

    private LoginJwtTestSupport() {
    }

    static void registerIssuance(DynamicPropertyRegistry registry) {
        registry.add(Hs256LoginAccessToken.SECRET, LoginJwtTestSupport::secretBase64);
        registry.add(Hs256LoginAccessToken.ISSUER, () -> ISSUER);
        registry.add(Hs256LoginAccessToken.AUDIENCE, () -> AUDIENCE);
        registry.add(Hs256LoginAccessToken.TTL, () -> "PT15M");
    }

    public static void registerConnected(DynamicPropertyRegistry registry) {
        registerIssuance(registry);
    }

    static String authorization(MvcResult result) {
        String value = result.getResponse().getHeader("Authorization");
        if (value == null || !value.startsWith("Bearer ")) {
            throw new IllegalStateException("Authorization Bearer 응답이 없습니다.");
        }
        return value;
    }

    static String accessToken(String authorization) {
        return authorization.substring("Bearer ".length());
    }

    static String algorithm(String token) {
        try {
            return SignedJWT.parse(token).getHeader().getAlgorithm().getName();
        } catch (Exception exception) {
            throw new IllegalStateException("로그인 토큰 헤더를 읽지 못했습니다.");
        }
    }

    public static String bearer(UUID memberUuid) {
        Instant now = Instant.now();
        return "Bearer " + signedHs256(
                memberUuid,
                now.minus(Duration.ofMinutes(1)),
                now.plus(Duration.ofMinutes(5)),
                null,
                SECRET);
    }

    static String bearerWithRoleClaim(UUID memberUuid) {
        Instant now = Instant.now();
        return "Bearer " + signedHs256(
                memberUuid,
                now.minus(Duration.ofMinutes(1)),
                now.plus(Duration.ofMinutes(5)),
                "ADMIN",
                SECRET);
    }

    static String bearerWithOtherSecret(UUID memberUuid) {
        Instant now = Instant.now();
        return "Bearer " + signedHs256(
                memberUuid,
                now.minus(Duration.ofMinutes(1)),
                now.plus(Duration.ofMinutes(5)),
                null,
                OTHER_SECRET);
    }

    static String rs256Bearer(UUID memberUuid) {
        Instant now = Instant.now();
        return "Bearer " + signedRs256(
                memberUuid,
                now.minus(Duration.ofMinutes(1)),
                now.plus(Duration.ofMinutes(5)));
    }

    static String expiredToken(UUID memberUuid) {
        Instant now = Instant.now();
        return signedHs256(
                memberUuid,
                now.minus(Duration.ofMinutes(10)),
                now.minus(Duration.ofMinutes(5)),
                null,
                SECRET);
    }

    private static String secretBase64() {
        return Base64.getEncoder().encodeToString(SECRET);
    }

    private static String signedHs256(
            UUID memberUuid,
            Instant issuedAt,
            Instant expiresAt,
            String role,
            byte[] secret) {
        try {
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.HS256).type(JOSEObjectType.JWT).build(),
                    claims(memberUuid, issuedAt, expiresAt, role));
            jwt.sign(new MACSigner(secret));
            return jwt.serialize();
        } catch (Exception exception) {
            throw new IllegalStateException("로그인 토큰을 만들지 못했습니다.");
        }
    }

    private static String signedRs256(UUID memberUuid, Instant issuedAt, Instant expiresAt) {
        try {
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).type(JOSEObjectType.JWT).build(),
                    claims(memberUuid, issuedAt, expiresAt, null));
            jwt.sign(new RSASSASigner((RSAPrivateKey) RSA_KEYS.getPrivate()));
            return jwt.serialize();
        } catch (Exception exception) {
            throw new IllegalStateException("로그인 토큰을 만들지 못했습니다.");
        }
    }

    private static JWTClaimsSet claims(UUID memberUuid, Instant issuedAt, Instant expiresAt, String role) {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .subject(memberUuid.toString())
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .issueTime(Date.from(issuedAt))
                .expirationTime(Date.from(expiresAt));
        if (role != null) {
            claims.claim("role", role);
        }
        return claims.build();
    }

    private static byte[] randomBytes() {
        byte[] bytes = new byte[Hs256Secret.MIN_KEY_BYTES];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }

    private static byte[] otherSecret() {
        byte[] other = randomBytes();
        if (Arrays.equals(other, SECRET)) {
            other[0] ^= 0x01;
        }
        return other;
    }

    private static KeyPair generateRsa() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            return generator.generateKeyPair();
        } catch (Exception exception) {
            throw new IllegalStateException("RS256 비교 토큰 키를 만들지 못했습니다.");
        }
    }
}
