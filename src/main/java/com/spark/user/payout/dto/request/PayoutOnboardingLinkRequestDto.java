package com.spark.user.payout.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor
public class PayoutOnboardingLinkRequestDto {

    @Schema(description = "ONBOARD는 미완료 계정의 account_onboarding. UPDATE는 완료 계정의 account_update.",
            allowableValues = {"ONBOARD", "UPDATE"},
            example = "ONBOARD")
    private String purpose;
}
