package com.spark.user.payout.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

import java.util.UUID;

@Getter
@Builder
public class PayoutAccountResponseDto {

    @Schema(description = "계좌 요약 UUID. 구매가 계좌를 고를 때 이 값을 쓴다.",
            example = "33333333-3333-4333-8333-333333333333")
    private final UUID accountId;

    private final UUID userId;

    @Schema(description = "Stripe Connected Account ID. acct_로 시작한다.", example = "acct_example")
    private final String stripeAccountId;

    @Schema(description = "Stripe 외부 은행 계좌 ID. ba_로 시작한다. 계좌번호 전체가 아니다.",
            example = "ba_example")
    private final String externalAccountId;

    private final String holderName;

    private final String bankName;

    @Schema(description = "Stripe routing_number가 20자 이하일 때만 둔다. 없으면 null.")
    private final String bankCode;

    @Schema(description = "끝 4자리. 전체 계좌번호는 없다.", example = "6789")
    private final String last4;

    @Schema(description = "PENDING, VERIFIED, FAILED만 저장한다. VERIFIED는 외부 계좌 status가 "
                    + "new, verified, validated이고 수취 capability가 active이며 현재 제출분이 없을 때다. "
                    + "FAILED와 PENDING은 선택할 수 없다.",
            allowableValues = {"PENDING", "VERIFIED", "FAILED"},
            example = "VERIFIED")
    private final String verificationStatus;

    private final boolean defaultAccount;
}
