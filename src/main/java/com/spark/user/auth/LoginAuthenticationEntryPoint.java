package com.spark.user.auth;

import com.spark.user.common.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.jwt.JwtValidationException;
import org.springframework.security.web.AuthenticationEntryPoint;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Locale;

final class LoginAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    @Override
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException exception) throws IOException {
        ErrorCode errorCode = classify(exception);
        response.setStatus(errorCode.getHttpStatus());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write(body(errorCode));
    }

    private static String body(ErrorCode errorCode) {
        return """
                {"timestamp":"%s","status":%d,"code":%d,"message":"%s"}
                """.formatted(
                LocalDateTime.now().format(TIMESTAMP),
                errorCode.getHttpStatus(),
                errorCode.getCode(),
                errorCode.getMessage()).trim();
    }

    private static ErrorCode classify(AuthenticationException exception) {
        if (expired(exception)) {
            return ErrorCode.LOGIN_EXPIRED;
        }
        if (exception instanceof OAuth2AuthenticationException || exception.getCause() != null) {
            if (!(exception instanceof OAuth2AuthenticationException) && !hasJwtCause(exception)) {
                return ErrorCode.LOGIN_REQUIRED;
            }
            return ErrorCode.LOGIN_TOKEN_INVALID;
        }
        return ErrorCode.LOGIN_REQUIRED;
    }

    private static boolean hasJwtCause(Throwable throwable) {
        Throwable current = throwable;
        for (int depth = 0; depth < 8 && current != null; depth++) {
            if (current instanceof JwtValidationException || current instanceof OAuth2AuthenticationException) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static boolean expired(Throwable throwable) {
        Throwable current = throwable;
        for (int depth = 0; depth < 8 && current != null; depth++) {
            if (current instanceof JwtValidationException validation) {
                for (OAuth2Error error : validation.getErrors()) {
                    if (containsExpired(error.getDescription()) || containsExpired(error.getErrorCode())) {
                        return true;
                    }
                }
            }
            if (current instanceof OAuth2AuthenticationException oauth) {
                OAuth2Error error = oauth.getError();
                if (error != null
                        && (containsExpired(error.getDescription()) || containsExpired(error.getErrorCode()))) {
                    return true;
                }
            }
            if (containsExpired(current.getMessage())) {
                return true;
            }
            current = current.getCause();
        }
        return false;
    }

    private static boolean containsExpired(String value) {
        return value != null && value.toLowerCase(Locale.ROOT).contains("expired");
    }
}
