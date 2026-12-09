package com.spark.user.payout.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

import java.time.Instant;

@Getter
@Builder
public class PayoutOnboardingLinkResponseDto {

    @Schema(
            description = "Stripe 호스팅 온보딩으로 이동할 URL. 계정 ID는 포함하지 않는다.",
            example = "https://connect.stripe.com/setup/s/example")
    private final String url;

    @Schema(description = "Account Link 만료 시각. 만료되면 같은 용도로 다시 발급한다.")
    private final Instant expiresAt;

    @Schema(description = "요청 purpose. ONBOARD 또는 UPDATE.", example = "ONBOARD")
    private final String purpose;

    @Schema(description = "Stripe Account Link type. account_onboarding 또는 account_update.",
            example = "account_onboarding")
    private final String linkType;
}
