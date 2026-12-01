package com.spark.user.email.repository;

import com.spark.user.email.entity.EmailChallenge;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface EmailChallengeRepository extends JpaRepository<EmailChallenge, Long> {

    // 과거 행은 비교하지 않고 최신 챌린지 한 건만 잠근다.
    // 잠금은 이 조회를 호출한 트랜잭션이 커밋되거나 롤백될 때까지 유지된다.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<EmailChallenge> findFirstByEmailAndPurposeOrderByChallengeIdDesc(String email, String purpose);

    // 1이면 최신 발송이 재발송 간격 안이다. 행이 없으면 빈 목록이다.
    // created_at은 DB 시각이라 JVM 시계와 비교하지 않는다.
    @Query(value = """
            SELECT CASE
                       WHEN UNIX_TIMESTAMP(created_at) > UNIX_TIMESTAMP(NOW(6)) - :intervalSeconds THEN 1
                       ELSE 0
                   END
            FROM email_challenge
            WHERE email = :email
              AND purpose = :purpose
            ORDER BY id DESC
            LIMIT 1
            """, nativeQuery = true)
    List<Long> findLatestSendInsideInterval(
            @Param("email") String email,
            @Param("purpose") String purpose,
            @Param("intervalSeconds") long intervalSeconds);

    @Query(value = """
            SELECT COUNT(*)
            FROM email_challenge
            WHERE email = :email
              AND purpose = :purpose
              AND UNIX_TIMESTAMP(created_at) > UNIX_TIMESTAMP(NOW(6)) - :windowSeconds
            """, nativeQuery = true)
    long countSendsInWindow(
            @Param("email") String email,
            @Param("purpose") String purpose,
            @Param("windowSeconds") long windowSeconds);
}
