package com.spark.user.email.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Duration;
import java.time.LocalDateTime;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "email_verification_limit")
public class EmailVerificationLimit {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long limitId;

    @Column(name = "email", nullable = false, length = 254)
    private String email;

    @Column(name = "purpose", nullable = false, length = 32)
    private String purpose;

    @Column(name = "failed_attempt_count", nullable = false)
    private int failedAttemptCount;

    @Column(name = "locked_until")
    private LocalDateTime lockedUntil;

    public static EmailVerificationLimit open(String email, String purpose) {
        EmailVerificationLimit limit = new EmailVerificationLimit();
        limit.email = email;
        limit.purpose = purpose;
        limit.failedAttemptCount = 0;
        return limit;
    }

    public boolean isLocked(LocalDateTime now) {
        return lockedUntil != null && lockedUntil.isAfter(now);
    }

    // 잠금 시각이 지나면 횟수를 비운다. 재발송은 이 메서드를 호출하지 않는다.
    public void releaseIfExpired(LocalDateTime now) {
        if (lockedUntil != null && !lockedUntil.isAfter(now)) {
            failedAttemptCount = 0;
            lockedUntil = null;
        }
    }

    public boolean recordFailure(LocalDateTime now, int maxAttempts, Duration lockDuration) {
        failedAttemptCount++;
        if (failedAttemptCount >= maxAttempts) {
            lockedUntil = now.plus(lockDuration);
            return true;
        }
        return false;
    }

    public void clearFailures() {
        failedAttemptCount = 0;
        lockedUntil = null;
    }
}
