package com.spark.user.payout.entity;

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

import java.util.UUID;

@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Entity
@Table(name = "member_stripe_account")
public class MemberStripeAccount extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long memberStripeAccountId;

    @JdbcTypeCode(SqlTypes.CHAR)
    @Column(name = "member_uuid", nullable = false, unique = true, length = 36)
    private UUID memberUuid;

    @Column(name = "stripe_account_id", nullable = false, unique = true, length = 255)
    private String stripeAccountId;

    public static MemberStripeAccount create(UUID memberUuid, String stripeAccountId) {
        MemberStripeAccount mapping = new MemberStripeAccount();
        mapping.memberUuid = memberUuid;
        mapping.stripeAccountId = stripeAccountId;
        return mapping;
    }
}
