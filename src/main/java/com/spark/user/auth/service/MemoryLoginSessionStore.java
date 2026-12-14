package com.spark.user.auth.service;

import com.spark.user.auth.RefreshTokenValues;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.member.entity.Member;
import com.spark.user.member.repository.MemberRepository;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

// JPA가 없는 테스트에서 로그인 응답 계약을 유지한다. 운영 프로필은 MySQL 저장소를 쓴다.
public final class MemoryLoginSessionStore implements LoginSessionStore {

    private final Clock clock;
    private final Duration absoluteTtl;
    private final ObjectProvider<MemberRepository> members;
    private final ConcurrentHashMap<UUID, Session> sessions = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, UUID> sessionByHash = new ConcurrentHashMap<>();
    private final Object lock = new Object();

    public MemoryLoginSessionStore(Clock clock, Duration absoluteTtl) {
        this(clock, absoluteTtl, null);
    }

    public MemoryLoginSessionStore(Clock clock, Duration absoluteTtl, ObjectProvider<MemberRepository> members) {
        this.clock = clock;
        this.absoluteTtl = absoluteTtl;
        this.members = members;
    }

    @Override
    public String open(UUID memberUuid) {
        synchronized (lock) {
            Session session = new Session(memberUuid, LocalDateTime.now(clock).plus(absoluteTtl));
            String refreshToken = RefreshTokenValues.newToken();
            String hash = RefreshTokenValues.hash(refreshToken);
            session.currentHash = hash;
            sessions.put(session.sessionUuid, session);
            sessionByHash.put(hash, session.sessionUuid);
            return refreshToken;
        }
    }

    @Override
    public RefreshRotation rotate(String refreshToken, AccessTokenIssuer accessTokenIssuer) {
        synchronized (lock) {
            Session session = find(refreshToken);
            if (session == null || session.revokedAt != null) {
                return RefreshRotation.rejected(ErrorCode.LOGIN_TOKEN_INVALID);
            }
            String hash = RefreshTokenValues.hash(refreshToken);
            LocalDateTime consumedAt = session.consumedAt.get(hash);
            LocalDateTime now = LocalDateTime.now(clock);
            if (consumedAt != null) {
                session.revokedAt = now;
                return RefreshRotation.rejected(ErrorCode.LOGIN_TOKEN_INVALID);
            }
            if (!session.absoluteExpiresAt.isAfter(now)) {
                return RefreshRotation.rejected(ErrorCode.LOGIN_EXPIRED);
            }
            Member member = memberOf(session.memberUuid);
            if (member == null) {
                return RefreshRotation.rejected(ErrorCode.LOGIN_TOKEN_INVALID);
            }
            if (member.isSuspended()) {
                return RefreshRotation.rejected(ErrorCode.MEMBER_SUSPENDED);
            }
            if (member.isWithdrawn()) {
                return RefreshRotation.rejected(ErrorCode.MEMBER_WITHDRAWN);
            }
            if (!member.isActive()) {
                return RefreshRotation.rejected(ErrorCode.LOGIN_TOKEN_INVALID);
            }
            if (!hash.equals(session.currentHash)) {
                session.revokedAt = now;
                return RefreshRotation.rejected(ErrorCode.LOGIN_TOKEN_INVALID);
            }
            session.consumedAt.put(hash, now);
            String next = RefreshTokenValues.newToken();
            String nextHash = RefreshTokenValues.hash(next);
            session.currentHash = nextHash;
            sessionByHash.put(nextHash, session.sessionUuid);
            try {
                String accessToken = accessTokenIssuer.issue(member.getMemberUuid());
                if (accessToken == null || accessToken.isBlank()) {
                    throw new IllegalStateException("로그인 토큰 발급이 연결되지 않았습니다.");
                }
                return RefreshRotation.issued(member, next).withAccessToken(accessToken);
            } catch (RuntimeException exception) {
                session.consumedAt.remove(hash);
                session.currentHash = hash;
                sessionByHash.remove(nextHash);
                throw exception;
            }
        }
    }

    @Override
    public UUID logout(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            return null;
        }
        synchronized (lock) {
            Session session = find(refreshToken);
            if (session == null || session.revokedAt != null) {
                return null;
            }
            session.revokedAt = LocalDateTime.now(clock);
            return session.memberUuid;
        }
    }

    @Override
    public void revokeAll(UUID memberUuid) {
        synchronized (lock) {
            LocalDateTime now = LocalDateTime.now(clock);
            for (Session session : sessions.values()) {
                if (memberUuid.equals(session.memberUuid) && session.revokedAt == null) {
                    session.revokedAt = now;
                }
            }
        }
    }

    private Session find(String refreshToken) {
        UUID sessionUuid = sessionByHash.get(RefreshTokenValues.hash(refreshToken));
        if (sessionUuid == null) {
            return null;
        }
        return sessions.get(sessionUuid);
    }

    private Member memberOf(UUID memberUuid) {
        if (members == null) {
            return null;
        }
        MemberRepository repository = members.getIfAvailable();
        if (repository == null) {
            return null;
        }
        return repository.findByMemberUuid(memberUuid).orElse(null);
    }

    private static final class Session {
        private final UUID sessionUuid = UUID.randomUUID();
        private final UUID memberUuid;
        private final LocalDateTime absoluteExpiresAt;
        private final java.util.Map<String, LocalDateTime> consumedAt = new java.util.HashMap<>();
        private String currentHash;
        private LocalDateTime revokedAt;

        private Session(UUID memberUuid, LocalDateTime absoluteExpiresAt) {
            this.memberUuid = memberUuid;
            this.absoluteExpiresAt = absoluteExpiresAt;
        }
    }
}
