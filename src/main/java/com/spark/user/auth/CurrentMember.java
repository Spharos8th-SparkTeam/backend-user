package com.spark.user.auth;

import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.member.entity.Member;
import com.spark.user.member.repository.MemberRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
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

    private final ObjectProvider<MemberRepository> memberRepository;

    public CurrentMember() {
        this(null);
    }

    @Autowired
    public CurrentMember(ObjectProvider<MemberRepository> memberRepository) {
        this.memberRepository = memberRepository;
    }

    public UUID requireMemberUuid() {
        ErrorCode failure = FAILURE.get();
        if (failure != null) {
            throw new BusinessException(failure);
        }
        UUID memberUuid = MEMBER_UUID.get();
        if (memberUuid != null) {
            rejectWithdrawn(memberUuid);
            return memberUuid;
        }
        UUID authenticatedMemberUuid = authenticatedMemberUuid();
        rejectWithdrawn(authenticatedMemberUuid);
        return authenticatedMemberUuid;
    }

    // 서명이 유효한 토큰이어도 탈퇴 회원은 보호 API를 열지 않는다.
    private void rejectWithdrawn(UUID memberUuid) {
        if (memberRepository == null) {
            return;
        }
        MemberRepository repository = memberRepository.getIfAvailable();
        if (repository == null) {
            return;
        }
        repository.findByMemberUuid(memberUuid)
                .filter(Member::isWithdrawn)
                .ifPresent(member -> {
                    throw new BusinessException(ErrorCode.MEMBER_WITHDRAWN);
                });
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
