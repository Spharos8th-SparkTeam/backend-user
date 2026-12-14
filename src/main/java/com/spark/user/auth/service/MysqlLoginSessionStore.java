package com.spark.user.auth.service;

import com.spark.user.auth.RefreshTokenValues;
import com.spark.user.auth.entity.MemberLoginSession;
import com.spark.user.auth.entity.MemberLoginSessionToken;
import com.spark.user.auth.repository.MemberLoginSessionRepository;
import com.spark.user.auth.repository.MemberLoginSessionTokenRepository;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.member.entity.Member;
import com.spark.user.member.repository.MemberRepository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.UUID;

// 재사용 폐기는 결과로 반환해 이 트랜잭션이 커밋된 뒤 401로 나간다.
// 성공 회전은 액세스 토큰 발급이 끝난 뒤에만 커밋한다. 발급 예외는 토큰 소진을 롤백한다.
public final class MysqlLoginSessionStore implements LoginSessionStore {

    private final MemberLoginSessionRepository sessions;
    private final MemberLoginSessionTokenRepository tokens;
    private final MemberRepository members;
    private final Clock clock;
    private final Duration absoluteTtl;
    private final TransactionTemplate required;
    private final TransactionTemplate requiresNew;

    public MysqlLoginSessionStore(
            MemberLoginSessionRepository sessions,
            MemberLoginSessionTokenRepository tokens,
            MemberRepository members,
            PlatformTransactionManager transactionManager,
            Clock clock,
            Duration absoluteTtl) {
        this.sessions = sessions;
        this.tokens = tokens;
        this.members = members;
        this.clock = clock;
        this.absoluteTtl = absoluteTtl;
        this.required = new TransactionTemplate(transactionManager);
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Override
    public String open(UUID memberUuid) {
        return required.execute(status -> {
            LocalDateTime expiresAt = LocalDateTime.now(clock).plus(absoluteTtl);
            MemberLoginSession session = MemberLoginSession.open(memberUuid, expiresAt);
            sessions.saveAndFlush(session);
            String refreshToken = RefreshTokenValues.newToken();
            tokens.saveAndFlush(MemberLoginSessionToken.current(
                    RefreshTokenValues.hash(refreshToken),
                    session.getSessionUuid()));
            return refreshToken;
        });
    }

    @Override
    public RefreshRotation rotate(String refreshToken, AccessTokenIssuer accessTokenIssuer) {
        return requiresNew.execute(status -> {
            RefreshRotation rotation = rotateLocked(refreshToken);
            if (!rotation.issued()) {
                return rotation;
            }
            String accessToken = accessTokenIssuer.issue(rotation.getMember().getMemberUuid());
            if (accessToken == null || accessToken.isBlank()) {
                throw new IllegalStateException("로그인 토큰 발급이 연결되지 않았습니다.");
            }
            return rotation.withAccessToken(accessToken);
        });
    }

    @Override
    public UUID logout(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            return null;
        }
        return required.execute(status -> logoutLocked(refreshToken));
    }

    @Override
    public void revokeAll(UUID memberUuid) {
        required.executeWithoutResult(status ->
                sessions.revokeActive(memberUuid, LocalDateTime.now(clock)));
    }

    private RefreshRotation rotateLocked(String refreshToken) {
        MemberLoginSessionToken token = tokens.findByTokenHashForUpdate(RefreshTokenValues.hash(refreshToken))
                .orElse(null);
        if (token == null) {
            return RefreshRotation.rejected(ErrorCode.LOGIN_TOKEN_INVALID);
        }
        MemberLoginSession session = lockedSession(token.getSessionUuid());
        if (session.revoked()) {
            return RefreshRotation.rejected(ErrorCode.LOGIN_TOKEN_INVALID);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (token.consumed()) {
            session.revoke(now);
            sessions.saveAndFlush(session);
            return RefreshRotation.rejected(ErrorCode.LOGIN_TOKEN_INVALID);
        }
        if (session.expiredAt(now)) {
            return RefreshRotation.rejected(ErrorCode.LOGIN_EXPIRED);
        }
        Member member = members.findByMemberUuid(session.getMemberUuid()).orElse(null);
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
        String next = RefreshTokenValues.newToken();
        token.consume(now);
        tokens.saveAndFlush(token);
        tokens.saveAndFlush(MemberLoginSessionToken.current(
                RefreshTokenValues.hash(next),
                session.getSessionUuid()));
        return RefreshRotation.issued(member, next);
    }

    private UUID logoutLocked(String refreshToken) {
        MemberLoginSessionToken token = tokens.findByTokenHashForUpdate(RefreshTokenValues.hash(refreshToken))
                .orElse(null);
        if (token == null) {
            return null;
        }
        MemberLoginSession session = lockedSession(token.getSessionUuid());
        if (session.revoked()) {
            return null;
        }
        session.revoke(LocalDateTime.now(clock));
        sessions.saveAndFlush(session);
        return session.getMemberUuid();
    }

    private MemberLoginSession lockedSession(UUID sessionUuid) {
        return sessions.findBySessionUuidForUpdate(sessionUuid)
                .orElseThrow(() -> new IllegalStateException("로그인 세션을 찾을 수 없습니다."));
    }
}
