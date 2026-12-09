package com.spark.user.payout.entity;

import com.spark.user.common.entity.BaseEntity;
import com.spark.user.payout.stripe.StripeBankAccount;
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
@Table(name = "member_payout_account")
public class MemberPayoutAccount extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long memberPayoutAccountId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "account_uuid", nullable = false, unique = true, length = 36)
    private UUID accountUuid;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "member_uuid", nullable = false, length = 36)
    private UUID memberUuid;

    @Column(name = "stripe_account_id", nullable = false, length = 255)
    private String stripeAccountId;

    @Column(name = "external_account_id", unique = true, length = 255)
    private String externalAccountId;

    @Column(name = "holder_name", length = 100)
    private String holderName;

    @Column(name = "bank_name", length = 100)
    private String bankName;

    @Column(name = "bank_code", length = 20)
    private String bankCode;

    @Column(name = "last4", length = 4)
    private String last4;

    @Column(name = "verification_status", nullable = false, length = 20)
    private String verificationStatus;

    @Column(name = "is_default", nullable = false)
    private boolean defaultAccount;

    @Column(name = "deleted_at")
    private LocalDateTime deletedAt;

    public static MemberPayoutAccount create(UUID memberUuid, String stripeAccountId, String externalAccountId) {
        MemberPayoutAccount account = new MemberPayoutAccount();
        account.accountUuid = UUID.randomUUID();
        account.memberUuid = memberUuid;
        account.stripeAccountId = stripeAccountId;
        account.externalAccountId = externalAccountId;
        account.verificationStatus = "PENDING";
        account.defaultAccount = false;
        return account;
    }

    public void applyStripeSummary(StripeBankAccount bank, String verificationStatus) {
        this.holderName = bank.holderName();
        this.bankName = bank.bankName();
        this.bankCode = limit(bank.bankCode(), 20);
        this.last4 = fourDigits(bank.last4());
        this.verificationStatus = verificationStatus;
        this.deletedAt = null;
        if (!"VERIFIED".equals(verificationStatus)) {
            this.defaultAccount = false;
        }
    }

    public void markDefault() {
        this.defaultAccount = true;
    }

    public void clearDefault() {
        this.defaultAccount = false;
    }

    public void markDeleted(LocalDateTime deletedAt) {
        this.deletedAt = deletedAt;
        this.defaultAccount = false;
    }

    private static String fourDigits(String value) {
        if (value == null || value.length() != 4) {
            return null;
        }
        return value;
    }

    private static String limit(String value, int maxLength) {
        if (value == null || value.isBlank() || value.length() > maxLength) {
            return null;
        }
        return value;
    }
}
