package com.spark.user.member.repository;

import com.spark.user.member.entity.Member;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface MemberRepository extends JpaRepository<Member, Long> {

    // API userId로 회원 원장을 찾는다. Long id는 외부 식별자가 아니다.
    Optional<Member> findByMemberUuid(UUID memberUuid);

    Optional<Member> findByEmail(String email);

    boolean existsByEmail(String email);

    boolean existsByNickname(String nickname);
}
