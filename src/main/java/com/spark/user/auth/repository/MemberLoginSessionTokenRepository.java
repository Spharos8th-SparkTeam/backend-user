package com.spark.user.auth.repository;

import com.spark.user.auth.entity.MemberLoginSessionToken;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface MemberLoginSessionTokenRepository extends JpaRepository<MemberLoginSessionToken, Long> {

    // 갱신과 로그아웃이 같은 토큰 행을 먼저 잠근다. 잠금 순서를 같게 해 교착을 피한다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select token
            from MemberLoginSessionToken token
            where token.tokenHash = :tokenHash
            """)
    Optional<MemberLoginSessionToken> findByTokenHashForUpdate(@Param("tokenHash") String tokenHash);
}
