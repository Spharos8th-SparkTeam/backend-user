package com.spark.user.auth.google;

import com.nimbusds.jose.RemoteKeySourceException;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.util.List;
import java.util.function.Supplier;

@Slf4j
final class GoogleJwksIdTokenVerifier implements GoogleIdTokenVerifier {

    static final String CERTIFICATES = "https://www.googleapis.com/oauth2/v3/certs";

    static final List<String> ISSUERS = List.of("https://accounts.google.com", "accounts.google.com");

    private static final int MAX_SUBJECT_LENGTH = 255;

    private static final int MAX_EMAIL_LENGTH = 254;

    private final GoogleAuthProperties properties;

    private final Supplier<JwtDecoder> decoders;

    private volatile JwtDecoder decoder;

    GoogleJwksIdTokenVerifier(GoogleAuthProperties properties) {
        this(properties, () -> NimbusJwtDecoder.withJwkSetUri(CERTIFICATES).build());
    }

    GoogleJwksIdTokenVerifier(GoogleAuthProperties properties, Supplier<JwtDecoder> decoders) {
        this.properties = properties;
        this.decoders = decoders;
    }

    @Override
    public GoogleIdentity verify(String idToken) {
        if (!properties.configured()) {
            throw new BusinessException(ErrorCode.GOOGLE_AUTH_NOT_CONFIGURED);
        }
        if (idToken == null || idToken.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_GOOGLE_ID_TOKEN);
        }
        try {
            return identityOf(decoder().decode(idToken), properties.requiredClientId());
        } catch (JwtException exception) {
            throw googleVerificationFailure(exception);
        }
    }

    // 서명·만료·형식 오류는 401/4107이다. 인증서 조회 실패만 503이다.
    private static BusinessException googleVerificationFailure(JwtException exception) {
        if (remoteKeyLookupFailure(exception)) {
            log.warn("Google JWKS lookup failed. type={}", exception.getClass().getSimpleName(), exception);
            return new BusinessException(ErrorCode.GOOGLE_AUTH_UNAVAILABLE);
        }
        log.debug("Google id token rejected. type={}", exception.getClass().getSimpleName());
        return new BusinessException(ErrorCode.INVALID_GOOGLE_ID_TOKEN);
    }

    // IO와 원격 키 조회만 인프라 장애로 본다. 원인 없는 JOSE 오류는 토큰 거절이다.
    private static boolean remoteKeyLookupFailure(Throwable throwable) {
        Throwable current = throwable;
        int depth = 0;
        while (current != null && depth < 16) {
            if (current instanceof IOException
                    || current instanceof RemoteKeySourceException
                    || current instanceof RestClientException) {
                return true;
            }
            current = current.getCause();
            depth++;
        }
        return false;
    }

    static GoogleIdentity identityOf(Jwt jwt, String clientId) {
        String issuer = issuerOf(jwt);
        if (!ISSUERS.contains(issuer)) {
            throw new BusinessException(ErrorCode.INVALID_GOOGLE_ID_TOKEN);
        }
        List<String> audience = jwt.getAudience();
        if (audience == null || audience.isEmpty() || !audience.contains(clientId)) {
            throw new BusinessException(ErrorCode.INVALID_GOOGLE_ID_TOKEN);
        }
        if (audience.size() > 1 && !clientId.equals(jwt.getClaim("azp"))) {
            throw new BusinessException(ErrorCode.INVALID_GOOGLE_ID_TOKEN);
        }
        String subject = jwt.getSubject();
        if (subject == null || subject.isBlank() || subject.length() > MAX_SUBJECT_LENGTH) {
            throw new BusinessException(ErrorCode.INVALID_GOOGLE_ID_TOKEN);
        }
        String email = presentedEmail(jwt);
        return new GoogleIdentity(subject, email, trustedEmail(email, jwt));
    }

    private JwtDecoder decoder() {
        JwtDecoder current = decoder;
        if (current == null) {
            synchronized (this) {
                current = decoder;
                if (current == null) {
                    try {
                        current = decoders.get();
                    } catch (RuntimeException exception) {
                        if (remoteKeyLookupFailure(exception)) {
                            log.warn(
                                    "Google JWKS decoder init failed. type={}",
                                    exception.getClass().getSimpleName(),
                                    exception);
                            throw new BusinessException(ErrorCode.GOOGLE_AUTH_UNAVAILABLE);
                        }
                        throw exception;
                    }
                    decoder = current;
                }
            }
        }
        return current;
    }

    private static String issuerOf(Jwt jwt) {
        Object claim = jwt.getClaims().get("iss");
        return claim == null ? "" : claim.toString();
    }

    private static String presentedEmail(Jwt jwt) {
        Object email = jwt.getClaim("email");
        if (!(email instanceof String value) || value.isBlank() || value.length() > MAX_EMAIL_LENGTH) {
            return null;
        }
        return value.trim();
    }

    // 검증된 Gmail과, email_verified가 참이고 hd가 있는 Workspace만 자체 인증을 생략한다.
    private static boolean trustedEmail(String email, Jwt jwt) {
        if (email == null || !emailVerified(jwt.getClaim("email_verified"))) {
            return false;
        }
        return gmail(email) || hostedDomain(jwt);
    }

    private static boolean gmail(String email) {
        int separator = email.lastIndexOf('@');
        if (separator < 1 || separator == email.length() - 1) {
            return false;
        }
        String domain = email.substring(separator + 1);
        return "gmail.com".equalsIgnoreCase(domain) || "googlemail.com".equalsIgnoreCase(domain);
    }

    private static boolean hostedDomain(Jwt jwt) {
        Object hostedDomain = jwt.getClaim("hd");
        return hostedDomain instanceof String value && !value.isBlank();
    }

    private static boolean emailVerified(Object claim) {
        return Boolean.TRUE.equals(claim) || "true".equals(claim);
    }
}
