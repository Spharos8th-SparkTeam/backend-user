package com.spark.user.auth;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

final class Hs256LoginAccessToken implements LoginAccessToken {

    static final String SECRET = "JWT_SECRET_BASE64";
    static final String ISSUER = "JWT_ISSUER";
    static final String AUDIENCE = "JWT_AUDIENCE";
    static final String TTL = "JWT_ACCESS_TOKEN_TTL";

    private final JwtEncoder encoder;
    private final String issuer;
    private final String audience;
    private final Duration ttl;
    private final Clock clock;

    Hs256LoginAccessToken(
            SecretKey secretKey,
            String issuer,
            String audience,
            Duration ttl,
            Clock clock) {
        this.encoder = new NimbusJwtEncoder(new ImmutableSecret<>(secretKey));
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
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();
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
