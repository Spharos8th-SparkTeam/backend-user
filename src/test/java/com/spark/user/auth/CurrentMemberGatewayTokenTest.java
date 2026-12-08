package com.spark.user.auth;

import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.Date;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CurrentMemberGatewayTokenTest {

    private static final byte[] SECRET = randomSecret();
    private static final byte[] OTHER_SECRET = otherSecret();
    private static final String SECRET_BASE64 = Base64.getEncoder().encodeToString(SECRET);

    private final CurrentMember currentMember = new CurrentMember(environmentWithSecret());

    @AfterEach
    void clearRequest() {
        currentMember.clear();
        RequestContextHolder.resetRequestAttributes();
        SecurityContextHolder.clearContext();
    }

    @Test
    void returnsStoredUuidWhenInternalTokenIsAbsent() {
        UUID memberUuid = UUID.randomUUID();
        currentMember.succeed(memberUuid);
        requestWithToken(null);

        assertThat(currentMember.requireMemberUuid()).isEqualTo(memberUuid);
    }

    @Test
    void returnsStoredUuidWhenInternalTokenHeaderIsBlank() {
        UUID memberUuid = UUID.randomUUID();
        currentMember.succeed(memberUuid);
        requestWithToken("  ");

        assertThat(currentMember.requireMemberUuid()).isEqualTo(memberUuid);
    }

    @Test
    void returnsStoredUuidWhenRequestIsAbsent() {
        UUID memberUuid = UUID.randomUUID();
        currentMember.succeed(memberUuid);

        assertThat(currentMember.requireMemberUuid()).isEqualTo(memberUuid);
    }

    @Test
    void returnsStoredUuidWhenInternalTokenMatches() {
        UUID memberUuid = UUID.randomUUID();
        currentMember.succeed(memberUuid);
        requestWithToken(internalToken(memberUuid, SECRET));

        assertThat(currentMember.requireMemberUuid()).isEqualTo(memberUuid);
    }

    @Test
    void rejectsStoredUuidWhenInternalTokenSubjectDiffers() {
        UUID memberUuid = UUID.randomUUID();
        currentMember.succeed(memberUuid);
        requestWithToken(internalToken(UUID.randomUUID(), SECRET));

        assertThatThrownBy(currentMember::requireMemberUuid)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.LOGIN_TOKEN_INVALID);
    }

    @Test
    void rejectsStoredUuidWhenInternalTokenUsesAnotherKey() {
        UUID memberUuid = UUID.randomUUID();
        currentMember.succeed(memberUuid);
        requestWithToken(internalToken(memberUuid, OTHER_SECRET));

        assertThatThrownBy(currentMember::requireMemberUuid)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.LOGIN_TOKEN_INVALID);
    }

    @Test
    void returnsJwtUuidWhenInternalTokenIsAbsent() {
        UUID memberUuid = UUID.randomUUID();
        authenticate(memberUuid);

        assertThat(currentMember.requireMemberUuid()).isEqualTo(memberUuid);
    }

    @Test
    void returnsJwtUuidWhenInternalTokenMatches() {
        UUID memberUuid = UUID.randomUUID();
        authenticate(memberUuid);
        requestWithToken(internalToken(memberUuid, SECRET));

        assertThat(currentMember.requireMemberUuid()).isEqualTo(memberUuid);
    }

    @Test
    void rejectsJwtUuidWhenInternalTokenSubjectDiffers() {
        authenticate(UUID.randomUUID());
        requestWithToken(internalToken(UUID.randomUUID(), SECRET));

        assertThatThrownBy(currentMember::requireMemberUuid)
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.LOGIN_TOKEN_INVALID);
    }

    @Test
    void returnsStoredUuidWithoutConfiguredSecretWhenInternalTokenIsAbsent() {
        CurrentMember localMember = new CurrentMember();
        UUID memberUuid = UUID.randomUUID();
        localMember.succeed(memberUuid);

        try {
            assertThat(localMember.requireMemberUuid()).isEqualTo(memberUuid);
        } finally {
            localMember.clear();
        }
    }

    private static MockEnvironment environmentWithSecret() {
        MockEnvironment environment = new MockEnvironment();
        environment.setProperty("GATEWAY_INTERNAL_TOKEN_SECRET", SECRET_BASE64);
        return environment;
    }

    private static void requestWithToken(String token) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        if (token != null) {
            request.addHeader("X-Internal-Token", token);
        }
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private static void authenticate(UUID memberUuid) {
        Instant now = Instant.now();
        Jwt jwt = Jwt.withTokenValue("access-token")
                .header("alg", "none")
                .subject(memberUuid.toString())
                .issuedAt(now.minusSeconds(5))
                .expiresAt(now.plusSeconds(300))
                .build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    private static String internalToken(UUID memberUuid, byte[] secret) {
        try {
            Instant now = Instant.now();
            SignedJWT jwt = new SignedJWT(
                    new JWSHeader.Builder(JWSAlgorithm.HS256).type(JOSEObjectType.JWT).build(),
                    new JWTClaimsSet.Builder()
                            .subject(memberUuid.toString())
                            .issueTime(Date.from(now.minusSeconds(5)))
                            .expirationTime(Date.from(now.plusSeconds(300)))
                            .build());
            jwt.sign(new MACSigner(secret));
            return jwt.serialize();
        } catch (Exception exception) {
            throw new IllegalStateException("내부 토큰을 만들지 못했습니다.");
        }
    }

    private static byte[] randomSecret() {
        byte[] bytes = new byte[Hs256Secret.MIN_KEY_BYTES];
        new SecureRandom().nextBytes(bytes);
        return bytes;
    }

    private static byte[] otherSecret() {
        byte[] other = randomSecret();
        if (Arrays.equals(other, SECRET)) {
            other[0] ^= 0x01;
        }
        return other;
    }
}
