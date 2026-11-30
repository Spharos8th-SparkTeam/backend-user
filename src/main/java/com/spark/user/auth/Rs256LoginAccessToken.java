package com.spark.user.auth;

import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.jwk.source.JWKSource;
import com.nimbusds.jose.proc.SecurityContext;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

final class Rs256LoginAccessToken implements LoginAccessToken {

    static final String PRIVATE_KEY = "JWT_PRIVATE_KEY";
    static final String PUBLIC_KEY = "JWT_PUBLIC_KEY";
    static final String ISSUER = "JWT_ISSUER";
    static final String AUDIENCE = "JWT_AUDIENCE";
    static final String TTL = "JWT_ACCESS_TOKEN_TTL";

    private final JwtEncoder encoder;
    private final String issuer;
    private final String audience;
    private final Duration ttl;
    private final Clock clock;

    Rs256LoginAccessToken(
            RSAPrivateKey privateKey,
            RSAPublicKey publicKey,
            String issuer,
            String audience,
            Duration ttl,
            Clock clock) {
        RSAKey jwk = new RSAKey.Builder(publicKey).privateKey(privateKey).build();
        JWKSource<SecurityContext> jwkSource = new ImmutableJWKSet<>(new com.nimbusds.jose.jwk.JWKSet(jwk));
        this.encoder = new NimbusJwtEncoder(jwkSource);
        this.issuer = issuer;
        this.audience = audience;
        this.ttl = ttl;
        this.clock = clock;
    }

    @Override
    public String issue(UUID memberUuid) {
        Instant issuedAt = clock.instant();
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .subject(memberUuid.toString())
                .issuer(issuer)
                .audience(List.of(audience))
                .issuedAt(issuedAt)
                .expiresAt(issuedAt.plus(ttl))
                .build();
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).type("JWT").build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }

    @Override
    public void deliver(String accessToken, HttpServletResponse response) {
        if (accessToken == null || accessToken.isBlank()) {
            throw new IllegalStateException("로그인 토큰 전달이 연결되지 않았습니다.");
        }
        response.setHeader(HttpHeaders.AUTHORIZATION, "Bearer " + accessToken);
    }
}
