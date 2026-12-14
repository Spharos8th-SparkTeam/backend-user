package com.spark.user.auth.repository;

import com.spark.user.auth.entity.MemberLoginSession;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

public interface MemberLoginSessionRepository extends JpaRepository<MemberLoginSession, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select session
            from MemberLoginSession session
            where session.sessionUuid = :sessionUuid
            """)
    Optional<MemberLoginSession> findBySessionUuidForUpdate(@Param("sessionUuid") UUID sessionUuid);

    // 호출 중인 트랜잭션에 합류한다. 비밀번호 변경이나 탈퇴가 롤백되면 같이 롤백된다.
    @Modifying(flushAutomatically = true)
    @Query("""
            update MemberLoginSession session
            set session.revokedAt = :revokedAt
            where session.memberUuid = :memberUuid
              and session.revokedAt is null
            """)
    int revokeActive(@Param("memberUuid") UUID memberUuid, @Param("revokedAt") LocalDateTime revokedAt);
}
