package com.spark.user.payout.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

import java.util.UUID;

@Getter
@Builder
public class PayoutAccountStatusResponseDto {

    private final UUID userId;

    @Schema(
            description = "UNREGISTERED는 매핑 없음. INCOMPLETE와 COMPLETE는 Stripe 계정 조회 결과다.",
            allowableValues = {"UNREGISTERED", "INCOMPLETE", "COMPLETE"},
            example = "INCOMPLETE")
    private final String registrationStatus;

    public static PayoutAccountStatusResponseDto unregistered(UUID userId) {
        return PayoutAccountStatusResponseDto.builder()
                .userId(userId)
                .registrationStatus("UNREGISTERED")
                .build();
    }
}
