package com.spark.user.payout.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor
public class PayoutBankAccountCreateRequestDto {

    @Schema(description = "Stripe.js가 발급한 은행 계좌 토큰. btok_로 시작한다. 원본 계좌번호는 넣지 않는다.",
            example = "btok_...")
    private String bankAccountToken;
}
