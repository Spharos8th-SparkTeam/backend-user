package com.spark.user.auth;

import com.spark.user.common.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

final class ServiceAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");

    @Override
    public void commence(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException exception) throws IOException {
        write(response);
    }

    static void write(HttpServletResponse response) throws IOException {
        ErrorCode errorCode = ErrorCode.SERVICE_AUTH_REQUIRED;
        response.setStatus(errorCode.getHttpStatus());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.getWriter().write("""
                {"timestamp":"%s","status":%d,"code":%d,"message":"%s"}
                """.formatted(
                LocalDateTime.now().format(TIMESTAMP),
                errorCode.getHttpStatus(),
                errorCode.getCode(),
                errorCode.getMessage()).trim());
    }
}
