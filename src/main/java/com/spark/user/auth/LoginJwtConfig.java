package com.spark.user.auth;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;

import javax.crypto.SecretKey;

import java.time.Clock;
import java.time.Duration;
import java.util.List;

@Configuration
public class LoginJwtConfig {

    // issuer, audience가 없어도 비어 있지 않은 비밀값은 기동 때 검사한다.
    @Bean
    Hs256SecretCheck hs256SecretCheck(Environment environment) {
        String secret = environment.getProperty(Hs256LoginAccessToken.SECRET);
        if (secret != null && !secret.isBlank()) {
            Hs256Secret.key(secret);
        }
        return new Hs256SecretCheck();
    }

    @Bean
    @Conditional(LoginJwtIssuanceCondition.class)
    LoginAccessToken loginAccessToken(Environment environment, Clock clock) {
        String issuer = required(environment, Hs256LoginAccessToken.ISSUER);
        String audience = required(environment, Hs256LoginAccessToken.AUDIENCE);
        Duration ttl = accessTokenTtl(environment.getProperty(Hs256LoginAccessToken.TTL));
        return new Hs256LoginAccessToken(
                secret(environment),
                issuer,
                audience,
                ttl,
                clock);
    }

    @Bean
    @Conditional(LoginJwtVerificationCondition.class)
    JwtDecoder loginJwtDecoder(Environment environment) {
        String issuer = required(environment, Hs256LoginAccessToken.ISSUER);
        String audience = required(environment, Hs256LoginAccessToken.AUDIENCE);
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(secret(environment))
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        OAuth2TokenValidator<Jwt> audienceValidator = new JwtClaimValidator<List<String>>(
                JwtClaimNames.AUD,
                values -> values != null && values.contains(audience));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(issuer),
                audienceValidator));
        return decoder;
    }

    private static SecretKey secret(Environment environment) {
        return Hs256Secret.key(required(environment, Hs256LoginAccessToken.SECRET));
    }

    private static Duration accessTokenTtl(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("JWT 유효 시간이 없습니다.");
        }
        try {
            Duration ttl = Duration.parse(value.trim());
            if (ttl.isZero() || ttl.isNegative()) {
                throw new IllegalStateException("JWT 유효 시간이 없습니다.");
            }
            return ttl;
        } catch (IllegalStateException exception) {
            throw exception;
        } catch (RuntimeException exception) {
            throw new IllegalStateException("JWT 유효 시간을 읽지 못했습니다.");
        }
    }

    private static String required(Environment environment, String name) {
        String value = environment.getProperty(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("JWT 설정이 없습니다.");
        }
        return value;
    }
}

final class Hs256SecretCheck {
}
