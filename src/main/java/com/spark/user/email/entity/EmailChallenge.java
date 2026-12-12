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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "email_challenge")
public class EmailChallenge {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long challengeId;

    @Column(name = "email", nullable = false, length = 254)
    private String email;

    @Column(name = "purpose", nullable = false, length = 32)
    private String purpose;

    // 확인 전에는 인증번호 해시, SIGNUP 확인 후에는 일회용 증표 해시.
    @Column(name = "code_hash", nullable = false, length = 100)
    private String codeHash;

    // 가입 트랜잭션에서만 연결한다. 롤백되면 비워져 만료 전 재시도가 가능하다.
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "member_uuid", length = 36)
    private UUID memberUuid;

    @Column(name = "expires_at", nullable = false)
    private LocalDateTime expiresAt;

    // 인증번호를 확인하면 채운다. SIGNUP에서는 이때 code_hash가 증표 해시로 바뀐다.
    @Column(name = "consumed_at")
    private LocalDateTime consumedAt;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private LocalDateTime createdAt;

    public static EmailChallenge issue(String email, String purpose, String codeHash, LocalDateTime expiresAt) {
        EmailChallenge challenge = new EmailChallenge();
        challenge.email = email;
        challenge.purpose = purpose;
        challenge.codeHash = codeHash;
        challenge.expiresAt = expiresAt;
        return challenge;
    }

    public String verificationCodeHash() {
        return codeHash;
    }

    public String verificationTokenHash() {
        return codeHash;
    }

    public boolean verificationCodeConsumed() {
        return consumedAt != null;
    }

    public boolean signupTokenConsumed() {
        return memberUuid != null;
    }

    public void consume(LocalDateTime consumedAt) {
        this.consumedAt = consumedAt;
    }

    public void replaceVerificationCodeWithToken(String verificationTokenHash, LocalDateTime confirmedAt) {
        this.codeHash = verificationTokenHash;
        this.consumedAt = confirmedAt;
    }

    public void attachToMember(UUID memberUuid) {
        this.memberUuid = memberUuid;
    }
}
