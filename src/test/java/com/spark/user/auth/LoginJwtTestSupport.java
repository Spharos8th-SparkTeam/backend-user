package com.spark.user.auth;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.web.servlet.MvcResult;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

public final class LoginJwtTestSupport {

    static final String ISSUER = "http://user-service.test";
    static final String AUDIENCE = "respark-local";

    private static final KeyPair KEYS = generate();

    private LoginJwtTestSupport() {
    }

    static void registerIssuance(DynamicPropertyRegistry registry) {
        registry.add(Rs256LoginAccessToken.PRIVATE_KEY, LoginJwtTestSupport::privatePem);
        registry.add(Rs256LoginAccessToken.PUBLIC_KEY, LoginJwtTestSupport::publicPem);
        registry.add(Rs256LoginAccessToken.ISSUER, () -> ISSUER);
        registry.add(Rs256LoginAccessToken.AUDIENCE, () -> AUDIENCE);
        registry.add(Rs256LoginAccessToken.TTL, () -> "PT15M");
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

    public static String bearer(UUID memberUuid) {
        Instant now = Instant.now();
        return "Bearer " + signed(memberUuid, now.minus(Duration.ofMinutes(1)), now.plus(Duration.ofMinutes(5)), null);
    }

    static String bearerWithRoleClaim(UUID memberUuid) {
        Instant now = Instant.now();
        return "Bearer " + signed(
                memberUuid,
                now.minus(Duration.ofMinutes(1)),
                now.plus(Duration.ofMinutes(5)),
                "ADMIN");
    }

    static String expiredToken(UUID memberUuid) {
        Instant now = Instant.now();
        return signed(memberUuid, now.minus(Duration.ofMinutes(10)), now.minus(Duration.ofMinutes(5)), null);
    }

    private static String signed(UUID memberUuid, Instant issuedAt, Instant expiresAt, String role) {
        JWTClaimsSet.Builder claims = new JWTClaimsSet.Builder()
                .subject(memberUuid.toString())
                .issuer(ISSUER)
                .audience(AUDIENCE)
                .issueTime(Date.from(issuedAt))
                .expirationTime(Date.from(expiresAt));
        if (role != null) {
            claims.claim("role", role);
        }
        try {
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.RS256).type(JOSEObjectType.JWT).build(),
                    claims.build());
            jwt.sign(new RSASSASigner((RSAPrivateKey) KEYS.getPrivate()));
            return jwt.serialize();
        } catch (Exception exception) {
            throw new IllegalStateException("로그인 토큰을 만들지 못했습니다.");
        }
    }

    private static String privatePem() {
        return pem("PRIVATE KEY", KEYS.getPrivate().getEncoded());
    }

    private static String publicPem() {
        return pem("PUBLIC KEY", KEYS.getPublic().getEncoded());
    }

    private static KeyPair generate() {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(2048);
            KeyPair keyPair = generator.generateKeyPair();
            if (!(keyPair.getPrivate() instanceof RSAPrivateKey) || !(keyPair.getPublic() instanceof RSAPublicKey)) {
                throw new IllegalStateException("RSA 키를 만들지 못했습니다.");
            }
            return keyPair;
        } catch (Exception exception) {
            throw new IllegalStateException("RSA 키를 만들지 못했습니다.");
        }
    }

    private static String pem(String type, byte[] encoded) {
        String body = Base64.getMimeEncoder(64, new byte[] {'\n'}).encodeToString(encoded);
        return "-----BEGIN " + type + "-----\n" + body + "\n-----END " + type + "-----\n";
    }
}
