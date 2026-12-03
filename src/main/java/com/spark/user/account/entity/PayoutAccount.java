package com.spark.user.account.entity;

import com.spark.user.common.entity.BaseEntity;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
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
@Table(name = "payout_account")
public class PayoutAccount extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long payoutAccountId;

    // API accountId는 Long id가 아니라 account_uuid다.
    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "account_uuid", nullable = false, unique = true, length = 36)
    private UUID accountUuid;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "member_uuid", nullable = false, length = 36)
    private UUID memberUuid;

    @Column(name = "holder_name", nullable = false, length = 100)
    private String holderName;

    @Column(name = "bank_name", nullable = false, length = 100)
    private String bankName;

    @Column(name = "bank_code", nullable = false, length = 20)
    private String bankCode;

    @Column(name = "account_number_cipher", nullable = false, length = 512)
    private String accountNumberCipher;

    @Column(name = "encryption_key_id", nullable = false, length = 64)
    private String encryptionKeyId;

    @Column(name = "is_default", nullable = false)
    private boolean defaultAccount;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    public static PayoutAccount create(
            UUID memberUuid,
            String holderName,
            String bankName,
            String bankCode,
            String accountNumberCipher,
            String encryptionKeyId,
            boolean defaultAccount) {
        PayoutAccount account = new PayoutAccount();
        account.accountUuid = UUID.randomUUID();
        account.memberUuid = memberUuid;
        account.holderName = requiredText(holderName, 100);
        account.bankName = requiredText(bankName, 100);
        account.bankCode = requiredText(bankCode, 20);
        account.accountNumberCipher = requiredText(accountNumberCipher, 512);
        account.encryptionKeyId = requiredText(encryptionKeyId, 64);
        account.defaultAccount = defaultAccount;
        return account;
    }

    public void clearDefault() {
        this.defaultAccount = false;
    }

    public void markDefault() {
        this.defaultAccount = true;
    }

    public void change(String holderName, String bankName, String bankCode) {
        if (holderName != null) {
            this.holderName = requiredText(holderName, 100);
        }
        if (bankName != null) {
            this.bankName = requiredText(bankName, 100);
        }
        if (bankCode != null) {
            this.bankCode = requiredText(bankCode, 20);
        }
    }

    public void replaceCipher(String accountNumberCipher, String encryptionKeyId) {
        this.accountNumberCipher = requiredText(accountNumberCipher, 512);
        this.encryptionKeyId = requiredText(encryptionKeyId, 64);
    }

    // 스키마는 활성 기본 계좌 0건을 허용하고, 기본 계좌 삭제 금지는 명세에 없다.
    public void markDeleted(LocalDateTime deletedAt) {
        this.deletedAt = deletedAt;
    }

    private static String requiredText(String value, int maxLength) {
        if (value == null || value.isBlank() || value.length() > maxLength) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        return value;
    }
}
