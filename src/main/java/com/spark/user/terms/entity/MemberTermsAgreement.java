package com.spark.user.terms.entity;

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
@Table(name = "member_terms_agreement")
public class MemberTermsAgreement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long agreementId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "member_uuid", nullable = false, length = 36)
    private UUID memberUuid;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "terms_uuid", nullable = false, length = 36)
    private UUID termsUuid;

    @Column(name = "terms_version", nullable = false, length = 40)
    private String termsVersion;

    // Connector/J는 TINYINT(1)을 BIT로 보고한다.
    @JdbcTypeCode(SqlTypes.BIT)
    @Column(name = "agreed", nullable = false)
    private boolean agreed;

    @Column(name = "agreed_at", nullable = false, insertable = false, updatable = false)
    private LocalDateTime agreedAt;

    public static MemberTermsAgreement create(
            UUID memberUuid,
            UUID termsUuid,
            String termsVersion,
            boolean agreed) {
        MemberTermsAgreement agreement = new MemberTermsAgreement();
        agreement.memberUuid = memberUuid;
        agreement.termsUuid = termsUuid;
        agreement.termsVersion = termsVersion;
        agreement.agreed = agreed;
        return agreement;
    }
}
