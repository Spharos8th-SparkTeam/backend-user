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
@Table(name = "terms_document")
public class TermsDocument {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long termsDocumentId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "terms_uuid", nullable = false, unique = true, length = 36)
    private UUID termsUuid;

    @Column(name = "terms_code", nullable = false, length = 40)
    private String termsCode;

    @Column(name = "version_label", nullable = false, length = 40)
    private String versionLabel;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "content_url", nullable = false, length = 500)
    private String contentUrl;

    // Connector/J는 TINYINT(1)을 BIT로 보고한다.
    @JdbcTypeCode(SqlTypes.BIT)
    @Column(name = "required_flag", nullable = false)
    private boolean requiredFlag;

    @Column(name = "effective_at", nullable = false)
    private LocalDateTime effectiveAt;

    @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
    private LocalDateTime createdAt;
}
