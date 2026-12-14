package com.spark.user.member.repository;

import com.spark.user.member.entity.MemberCredential;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface MemberCredentialRepository extends JpaRepository<MemberCredential, UUID> {

    // 호출 트랜잭션의 영속성 컨텍스트에 있던 행을 다시 주지 않게, 잠금 조회는 그 트랜잭션에서 처음 읽는다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select credential
            from MemberCredential credential
            where credential.memberUuid = :memberUuid
            """)
    Optional<MemberCredential> findByMemberUuidForUpdate(@Param("memberUuid") UUID memberUuid);
}
