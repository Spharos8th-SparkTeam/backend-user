package com.spark.user.member.entity;

import com.spark.user.common.entity.BaseEntity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "member")
public class Member extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long memberId;

    // API userId는 Long id가 아니라 member_uuid다.
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "member_uuid", nullable = false, unique = true, length = 36)
    private UUID memberUuid;

    @Column(name = "email", nullable = false, unique = true, length = 254)
    private String email;

    @Column(name = "nickname", nullable = false, unique = true, length = 30)
    private String nickname;

    @Column(name = "profile_image_key", length = 255)
    private String profileImageKey;

    @Column(name = "preferred_language", nullable = false, length = 8)
    private String preferredLanguage;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    @Column(name = "email_verified_at")
    private LocalDateTime emailVerifiedAt;

    @Column(name = "suspended_until")
    private LocalDateTime suspendedUntil;

    @Column(name = "withdrawn_at")
    private LocalDateTime withdrawnAt;

    public static Member createForSignup(String email, String nickname, String preferredLanguage) {
        Member member = new Member();
        member.memberUuid = UUID.randomUUID();
        member.email = email;
        member.nickname = nickname;
        member.preferredLanguage = preferredLanguage;
        member.status = "ACTIVE";
        return member;
    }

    public void markEmailVerified(LocalDateTime verifiedAt) {
        this.emailVerifiedAt = verifiedAt;
    }

    public boolean isActive() {
        return "ACTIVE".equals(status);
    }

    public boolean isSuspended() {
        return "SUSPENDED".equals(status);
    }

    public boolean isWithdrawn() {
        return "WITHDRAWN".equals(status);
    }
}
