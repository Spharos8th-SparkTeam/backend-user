package com.spark.user.auth;

import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class CurrentMember {

    private static final ThreadLocal<UUID> MEMBER_UUID = new ThreadLocal<>();
    private static final ThreadLocal<ErrorCode> FAILURE = new ThreadLocal<>();

    public UUID requireMemberUuid() {
        ErrorCode failure = FAILURE.get();
        if (failure != null) {
            throw new BusinessException(failure);
        }
        UUID memberUuid = MEMBER_UUID.get();
        if (memberUuid != null) {
            return memberUuid;
        }
        return authenticatedMemberUuid();
    }

    public void requireOwnUser(UUID userId) {
        UUID authenticatedMemberUuid = requireMemberUuid();
        if (!authenticatedMemberUuid.equals(userId)) {
            throw new BusinessException(ErrorCode.OTHER_MEMBER_PROFILE);
        }
    }

    private static UUID authenticatedMemberUuid() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication)) {
            throw new BusinessException(ErrorCode.LOGIN_REQUIRED);
        }
        Jwt jwt = jwtAuthentication.getToken();
        String subject = jwt.getSubject();
        if (subject == null || subject.isBlank()) {
            throw new BusinessException(ErrorCode.LOGIN_TOKEN_INVALID);
        }
        try {
            return UUID.fromString(subject);
        } catch (IllegalArgumentException exception) {
            throw new BusinessException(ErrorCode.LOGIN_TOKEN_INVALID);
        }
    }

    void succeed(UUID memberUuid) {
        FAILURE.remove();
        MEMBER_UUID.set(memberUuid);
    }

    void fail(ErrorCode errorCode) {
        MEMBER_UUID.remove();
        FAILURE.set(errorCode);
    }

    void clear() {
        MEMBER_UUID.remove();
        FAILURE.remove();
    }
}
