package com.spark.user.auth.entity;

import com.spark.user.common.entity.BaseEntity;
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
@Table(name = "member_login_session")
public class MemberLoginSession extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long memberLoginSessionId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "session_uuid", nullable = false, unique = true, length = 36)
    private UUID sessionUuid;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "member_uuid", nullable = false, length = 36)
    private UUID memberUuid;

    // 로그인 때 정한 시각이다. 갱신은 이 값을 늘리지 않는다.
    @Column(name = "absolute_expires_at", nullable = false)
    private LocalDateTime absoluteExpiresAt;

    @Column(name = "revoked_at")
    private LocalDateTime revokedAt;

    public static MemberLoginSession open(UUID memberUuid, LocalDateTime absoluteExpiresAt) {
        MemberLoginSession session = new MemberLoginSession();
        session.sessionUuid = UUID.randomUUID();
        session.memberUuid = memberUuid;
        session.absoluteExpiresAt = absoluteExpiresAt;
        return session;
    }

    public void revoke(LocalDateTime revokedAt) {
        if (this.revokedAt == null) {
            this.revokedAt = revokedAt;
        }
    }

    public boolean revoked() {
        return revokedAt != null;
    }

    public boolean expiredAt(LocalDateTime now) {
        return !absoluteExpiresAt.isAfter(now);
    }
}
