package com.spark.user.auth.entity;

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
@Table(name = "member_login_session_token")
public class MemberLoginSessionToken {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long memberLoginSessionTokenId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "token_hash", nullable = false, unique = true, length = 64)
    private String tokenHash;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "session_uuid", nullable = false, length = 36)
    private UUID sessionUuid;

    @Column(name = "consumed_at")
    private LocalDateTime consumedAt;

    public static MemberLoginSessionToken current(String tokenHash, UUID sessionUuid) {
        MemberLoginSessionToken token = new MemberLoginSessionToken();
        token.tokenHash = tokenHash;
        token.sessionUuid = sessionUuid;
        return token;
    }

    public void consume(LocalDateTime consumedAt) {
        this.consumedAt = consumedAt;
    }

    public boolean consumed() {
        return consumedAt != null;
    }
}
