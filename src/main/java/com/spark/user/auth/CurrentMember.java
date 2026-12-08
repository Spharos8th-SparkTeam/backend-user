package com.spark.user.auth;

import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.member.entity.Member;
import com.spark.user.member.repository.MemberRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.util.Optional;
import java.util.UUID;

@Component
public class CurrentMember {

    private static final ThreadLocal<UUID> MEMBER_UUID = new ThreadLocal<>();
    private static final ThreadLocal<ErrorCode> FAILURE = new ThreadLocal<>();
    private static final String LOCAL_INTERNAL_SECRET = "ZmVkY2JhOTg3NjU0MzIxMGZlZGNiYTk4NzY1NDMyMTA=";

    private final Environment environment;
    private final ObjectProvider<MemberRepository> memberRepository;

    public CurrentMember() {
        this(null, null);
    }

    public CurrentMember(Environment environment) {
        this(environment, null);
    }

    public CurrentMember(ObjectProvider<MemberRepository> memberRepository) {
        this(null, memberRepository);
    }

    @Autowired
    public CurrentMember(Environment environment, ObjectProvider<MemberRepository> memberRepository) {
        this.environment = environment;
        this.memberRepository = memberRepository;
    }

    public UUID requireMemberUuid() {
        UUID memberUuid = authenticatedMemberUuid();
        rejectWithdrawn(memberUuid);
        return memberUuid;
    }

    // 토큰, Gateway 내부 토큰, 경로의 본인 UUID만 대조한다. 회원 행은 읽지 않는다.
    public void requireOwnAuthenticatedUser(UUID userId) {
        UUID authenticatedMemberUuid = authenticatedMemberUuid();
        if (!authenticatedMemberUuid.equals(userId)) {
            throw new BusinessException(ErrorCode.OTHER_MEMBER_PROFILE);
        }
    }

    public void requireOwnUser(UUID userId) {
        UUID authenticatedMemberUuid = requireMemberUuid();
        if (!authenticatedMemberUuid.equals(userId)) {
            throw new BusinessException(ErrorCode.OTHER_MEMBER_PROFILE);
        }
    }

    // 읽기 API는 잠금 없이 탈퇴 회원을 막는다. 쓰기 잠금보다 먼저 호출하지 않는다.
    private void rejectWithdrawn(UUID memberUuid) {
        if (memberRepository == null) {
            return;
        }
        MemberRepository repository = memberRepository.getIfAvailable();
        if (repository == null) {
            return;
        }
        Optional<Member> found = repository.findByMemberUuid(memberUuid);
        if (found != null && found.filter(Member::isWithdrawn).isPresent()) {
            throw new BusinessException(ErrorCode.MEMBER_WITHDRAWN);
        }
    }

    private UUID authenticatedMemberUuid() {
        ErrorCode failure = FAILURE.get();
        if (failure != null) {
            throw new BusinessException(failure);
        }
        UUID memberUuid = MEMBER_UUID.get();
        if (memberUuid != null) {
            verifyGatewayMember(memberUuid);
            return memberUuid;
        }
        UUID jwtMemberUuid = jwtMemberUuid();
        verifyGatewayMember(jwtMemberUuid);
        return jwtMemberUuid;
    }

    private void verifyGatewayMember(UUID memberUuid) {
        UUID gatewayMemberUuid = gatewayMemberUuid();
        if (gatewayMemberUuid != null && !gatewayMemberUuid.equals(memberUuid)) {
            throw new BusinessException(ErrorCode.LOGIN_TOKEN_INVALID);
        }
    }

    private UUID jwtMemberUuid() {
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

    private UUID gatewayMemberUuid() {
        if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
            return null;
        }
        String token = attributes.getRequest().getHeader("X-Internal-Token");
        if (token == null || token.isBlank()) {
            return null;
        }
        String secret = environment == null ? null : environment.getProperty("GATEWAY_INTERNAL_TOKEN_SECRET");
        if (secret == null || secret.isBlank()) {
            secret = LOCAL_INTERNAL_SECRET;
        }
        try {
            JwtDecoder decoder = NimbusJwtDecoder.withSecretKey(Hs256Secret.key(secret))
                    .macAlgorithm(MacAlgorithm.HS256)
                    .build();
            return UUID.fromString(decoder.decode(token).getSubject());
        } catch (RuntimeException exception) {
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
