package com.spark.user.email.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class EmailVerificationResponseDto {

    private final String email;
    private final String purpose;
    private final LocalDateTime expiresAt;

    @Schema(description = "SIGNUP 또는 SOCIAL_SIGNUP 확인 성공(200)에서만 반환하는 일회용 증표. 발송(201)에는 없다.")
    private final String verificationToken;
}
