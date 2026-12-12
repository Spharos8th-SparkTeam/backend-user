package com.spark.user.member.repository;

import com.spark.user.member.entity.Member;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface MemberRepository extends JpaRepository<Member, Long> {

    // API userId로 회원 원장을 찾는다. Long id는 외부 식별자가 아니다.
    Optional<Member> findByMemberUuid(UUID memberUuid);

    // 배송지 변경의 첫 조회다. 일반 조회 뒤에 다시 잠그지 않는다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select member
            from Member member
            where member.memberUuid = :memberUuid
            """)
    Optional<Member> findByMemberUuidForUpdate(@Param("memberUuid") UUID memberUuid);

    Optional<Member> findByEmail(String email);

    boolean existsByEmail(String email);

    boolean existsByNickname(String nickname);
}
