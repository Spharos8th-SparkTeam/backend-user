package com.spark.user.auth.google;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.RemoteKeySourceException;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.SecurityContext;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.ConnectException;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GoogleJwksIdTokenVerifierTest {

    private static final String CLIENT_ID = "test-client";

    private static RSAKey rsaKey;

    private static NimbusJwtEncoder encoder;

    private static JwtDecoder decoder;

    @BeforeAll
    static void keys() throws Exception {
        rsaKey = new RSAKeyGenerator(2048).keyID("google-test").generate();
        encoder = new NimbusJwtEncoder(new ImmutableJWKSet<SecurityContext>(new JWKSet(rsaKey)));
        decoder = NimbusJwtDecoder.withPublicKey(rsaKey.toRSAPublicKey()).build();
    }

    @Test
    void missingClientIdFailsBeforeDecoding() {
        GoogleAuthProperties properties = new GoogleAuthProperties();
        GoogleJwksIdTokenVerifier verifier = new GoogleJwksIdTokenVerifier(properties, () -> {
            throw new AssertionError("decoder");
        });

        assertThatThrownBy(() -> verifier.verify("header.payload.signature"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.GOOGLE_AUTH_NOT_CONFIGURED);
    }

    @Test
    void acceptsVerifiedEmailAndBothGoogleIssuers() {
        GoogleIdentity httpsIssuer = verify(token("https://accounts.google.com", List.of(CLIENT_ID), "sub-1", true, 300));
        assertThat(httpsIssuer.getSubject()).isEqualTo("sub-1");
        assertThat(httpsIssuer.getVerifiedEmail()).isEqualTo("user@gmail.com");
        assertThat(httpsIssuer.isEmailTrusted()).isTrue();

        Jwt plainIssuer = jwt("accounts.google.com", List.of(CLIENT_ID), "sub-2", "true");
        GoogleIdentity identity = GoogleJwksIdTokenVerifier.identityOf(plainIssuer, CLIENT_ID);
        assertThat(identity.getSubject()).isEqualTo("sub-2");
        assertThat(identity.getVerifiedEmail()).isEqualTo("user@gmail.com");
    }

    @Test
    void rejectsOtherClientExpiredTokenBadSignatureAndUnverifiedEmail() {
        assertRejected(token("https://accounts.google.com", List.of("other-client"), "sub-1", true, 300));
        assertRejected(token("https://accounts.google.com", List.of(CLIENT_ID), "sub-1", true, -180));
        assertRejected(token("https://evil.example", List.of(CLIENT_ID), "sub-1", true, 300));
        String signed = token("https://accounts.google.com", List.of(CLIENT_ID), "sub-1", true, 300);
        assertRejected(signed.substring(0, signed.length() - 2) + "aa");

        GoogleIdentity unverified = verify(token(
                "https://accounts.google.com",
                List.of(CLIENT_ID),
                "sub-3",
                false,
                300));
        assertThat(unverified.getVerifiedEmail()).isNull();
        assertThat(unverified.getEmail()).isEqualTo("user@gmail.com");
        assertThat(unverified.isEmailTrusted()).isFalse();
    }

    @Test
    void verifiedGmailAndWorkspaceSkipSelfVerification() {
        GoogleIdentity gmail = GoogleJwksIdTokenVerifier.identityOf(
                emailJwt("User@Gmail.com", true, null),
                CLIENT_ID);
        assertThat(gmail.isEmailTrusted()).isTrue();
        assertThat(gmail.getVerifiedEmail()).isEqualTo("User@Gmail.com");

        GoogleIdentity googleMail = GoogleJwksIdTokenVerifier.identityOf(
                emailJwt("user@googlemail.com", true, null),
                CLIENT_ID);
        assertThat(googleMail.isEmailTrusted()).isTrue();

        GoogleIdentity workspace = GoogleJwksIdTokenVerifier.identityOf(
                emailJwt("user@company.example", true, "company.example"),
                CLIENT_ID);
        assertThat(workspace.isEmailTrusted()).isTrue();
        assertThat(workspace.getVerifiedEmail()).isEqualTo("user@company.example");
    }

    @Test
    void verifiedExternalEmailWithoutHostedDomainIsNotTrusted() {
        GoogleIdentity external = GoogleJwksIdTokenVerifier.identityOf(
                emailJwt("user@naver.com", true, null),
                CLIENT_ID);
        assertThat(external.getEmail()).isEqualTo("user@naver.com");
        assertThat(external.isEmailTrusted()).isFalse();
        assertThat(external.getVerifiedEmail()).isNull();

        GoogleIdentity blankHostedDomain = GoogleJwksIdTokenVerifier.identityOf(
                emailJwt("user@naver.com", true, " "),
                CLIENT_ID);
        assertThat(blankHostedDomain.isEmailTrusted()).isFalse();

        GoogleIdentity unverifiedWorkspace = GoogleJwksIdTokenVerifier.identityOf(
                emailJwt("user@company.example", false, "company.example"),
                CLIENT_ID);
        assertThat(unverifiedWorkspace.getEmail()).isEqualTo("user@company.example");
        assertThat(unverifiedWorkspace.isEmailTrusted()).isFalse();
    }

    @Test
    void remoteKeyLookupFailureIsUnavailable() {
        JwtDecoder jwksDown = token -> {
            throw new JwtException(
                    "jwks",
                    new RemoteKeySourceException("fetch failed", new ConnectException("refused")));
        };
        BusinessException lookup = verifyFailure(jwksDown);
        assertThat(lookup.getErrorCode()).isEqualTo(ErrorCode.GOOGLE_AUTH_UNAVAILABLE);
        assertThat(lookup.getErrorCode().getHttpStatus()).isEqualTo(503);
        assertThat(lookup.getErrorCode().getCode()).isEqualTo(5030);

        GoogleJwksIdTokenVerifier initFailure = new GoogleJwksIdTokenVerifier(properties(), () -> {
            throw new UncheckedIOException(new IOException("jwks init"));
        });
        assertThatThrownBy(() -> initFailure.verify("header.payload.signature"))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.GOOGLE_AUTH_UNAVAILABLE);
    }

    @Test
    void invalidOrAmbiguousJwtStaysInvalidToken() {
        assertDecoderRejected(token -> {
            throw new BadJwtException("malformed");
        });
        assertDecoderRejected(token -> {
            throw new JwtException("jose", new JOSEException("unsupported algorithm"));
        });
    }

    @Test
    void multipleAudiencesRequireAuthorizedParty() {
        Jwt missingAzp = jwt("https://accounts.google.com", List.of(CLIENT_ID, "other-client"), "sub-4", true);
        assertThatThrownBy(() -> GoogleJwksIdTokenVerifier.identityOf(missingAzp, CLIENT_ID))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_GOOGLE_ID_TOKEN);

        Jwt withAzp = Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .issuer("https://accounts.google.com")
                .audience(List.of(CLIENT_ID, "other-client"))
                .subject("sub-5")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .claim("azp", CLIENT_ID)
                .claim("email", "user@gmail.com")
                .claim("email_verified", true)
                .build();
        assertThat(GoogleJwksIdTokenVerifier.identityOf(withAzp, CLIENT_ID).getSubject()).isEqualTo("sub-5");
    }

    private static GoogleIdentity verify(String token) {
        return new GoogleJwksIdTokenVerifier(properties(), () -> decoder).verify(token);
    }

    private static BusinessException verifyFailure(JwtDecoder failing) {
        GoogleJwksIdTokenVerifier verifier = new GoogleJwksIdTokenVerifier(properties(), () -> failing);
        try {
            verifier.verify("header.payload.signature");
        } catch (BusinessException exception) {
            return exception;
        }
        throw new AssertionError("expected BusinessException");
    }

    private static void assertDecoderRejected(JwtDecoder failing) {
        assertThat(verifyFailure(failing).getErrorCode()).isEqualTo(ErrorCode.INVALID_GOOGLE_ID_TOKEN);
    }

    private static GoogleAuthProperties properties() {
        GoogleAuthProperties properties = new GoogleAuthProperties();
        properties.setClientId(CLIENT_ID);
        return properties;
    }

    private static void assertRejected(String token) {
        assertThatThrownBy(() -> verify(token))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_GOOGLE_ID_TOKEN);
    }

    private static String token(
            String issuer,
            List<String> audience,
            String subject,
            boolean emailVerified,
            long expiresInSeconds) {
        Instant now = Instant.now();
        Instant expiresAt = now.plusSeconds(expiresInSeconds);
        Instant issuedAt = expiresAt.minusSeconds(60);
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(issuer)
                .audience(audience)
                .subject(subject)
                .issuedAt(issuedAt)
                .expiresAt(expiresAt)
                .claim("email", "user@gmail.com")
                .claim("email_verified", emailVerified)
                .build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    private static Jwt emailJwt(String email, boolean emailVerified, String hostedDomain) {
        Jwt.Builder builder = Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .issuer("https://accounts.google.com")
                .audience(List.of(CLIENT_ID))
                .subject("external-sub")
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .claim("email", email)
                .claim("email_verified", emailVerified);
        if (hostedDomain != null) {
            builder.claim("hd", hostedDomain);
        }
        return builder.build();
    }

    private static Jwt jwt(String issuer, List<String> audience, String subject, Object emailVerified) {
        return Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .issuer(issuer)
                .audience(audience)
                .subject(subject)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(60))
                .claim("email", "user@gmail.com")
                .claim("email_verified", emailVerified)
                .build();
    }
}
