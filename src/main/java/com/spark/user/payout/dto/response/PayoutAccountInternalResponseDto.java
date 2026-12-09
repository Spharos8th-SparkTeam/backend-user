package com.spark.user.payout.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

import java.util.UUID;

@Getter
@Builder
public class PayoutAccountInternalResponseDto {

    private final UUID userId;

    @Schema(
            description = "UNREGISTERED는 매핑 없음. INCOMPLETE와 COMPLETE는 Stripe 계정 조회 결과다.",
            allowableValues = {"UNREGISTERED", "INCOMPLETE", "COMPLETE"},
            example = "UNREGISTERED")
    private final String registrationStatus;

    @Schema(
            description = "member_stripe_account의 Connected Account ID. 매핑이 없으면 null. "
                    + "본인 상태 API에는 넣지 않는다.",
            example = "acct_example",
            nullable = true)
    private final String stripeAccountId;

    @Schema(description = "Stripe 은행 계좌의 예금주. 없으면 null. DB에 저장하지 않는다.", nullable = true)
    private final String holderName;

    @Schema(description = "Stripe 은행 계좌의 은행명. 없으면 null. DB에 저장하지 않는다.", nullable = true)
    private final String bankName;

    @Schema(description = "Stripe 은행 계좌의 끝 4자리. 없으면 null. DB에 저장하지 않는다.", nullable = true)
    private final String last4;

    public static PayoutAccountInternalResponseDto unregistered(UUID userId) {
        return PayoutAccountInternalResponseDto.builder()
                .userId(userId)
                .registrationStatus("UNREGISTERED")
                .build();
    }
}
