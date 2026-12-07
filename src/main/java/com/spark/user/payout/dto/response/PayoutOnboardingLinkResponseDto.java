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

    @Schema(description = "Account Link 만료 시각. 만료되면 같은 회원으로 링크를 다시 발급한다.")
    private final Instant expiresAt;
}
