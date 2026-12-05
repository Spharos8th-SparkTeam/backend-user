package com.spark.user.auth;

import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

@Component
public class ServiceApiToken {

    public static final String HEADER = "X-Service-Token";

    private final String expected;

    public ServiceApiToken(Environment environment) {
        this.expected = environment.getProperty("SERVICE_API_TOKEN", "");
    }

    public void require() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            throw new BusinessException(ErrorCode.LOGIN_REQUIRED);
        }
        HttpServletRequest request = attributes.getRequest();
        String actual = request.getHeader(HEADER);
        if (expected == null || expected.isBlank() || actual == null
                || !MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), actual.getBytes(StandardCharsets.UTF_8))) {
            throw new BusinessException(ErrorCode.LOGIN_REQUIRED);
        }
    }
}
