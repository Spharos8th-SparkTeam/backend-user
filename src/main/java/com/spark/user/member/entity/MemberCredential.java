package com.spark.user.member.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
@Table(name = "member_credential")
public class MemberCredential {

    @Id
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "member_uuid", nullable = false, length = 36)
    private UUID memberUuid;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    @Column(name = "password_changed_at", nullable = false, insertable = false)
    private LocalDateTime passwordChangedAt;

    public static MemberCredential create(UUID memberUuid, String passwordHash) {
        MemberCredential credential = new MemberCredential();
        credential.memberUuid = memberUuid;
        credential.passwordHash = passwordHash;
        return credential;
    }

    public void replacePassword(String passwordHash, LocalDateTime changedAt) {
        this.passwordHash = passwordHash;
        this.passwordChangedAt = changedAt;
    }
}
