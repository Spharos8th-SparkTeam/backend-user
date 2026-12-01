package com.spark.user.email.repository;

import com.spark.user.email.entity.EmailVerificationLimit;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface EmailVerificationLimitRepository extends JpaRepository<EmailVerificationLimit, Long> {

    // 이미 있는 행의 실패 횟수는 바꾸지 않는다. 재발송으로 횟수가 되돌아가지 않게 한다.
    @Modifying(flushAutomatically = true)
    @Query(value = """
            INSERT IGNORE INTO email_verification_limit (email, purpose, failed_attempt_count)
            VALUES (:email, :purpose, 0)
            """, nativeQuery = true)
    int insertIgnore(@Param("email") String email, @Param("purpose") String purpose);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select limitRow
            from EmailVerificationLimit limitRow
            where limitRow.email = :email
              and limitRow.purpose = :purpose
            """)
    Optional<EmailVerificationLimit> findByEmailAndPurposeForUpdate(
            @Param("email") String email,
            @Param("purpose") String purpose);
}
