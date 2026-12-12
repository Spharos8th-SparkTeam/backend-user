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

    @Schema(description = "확인 200에서만 반환하는 용도별 일회용 증표. "
            + "SIGNUP, SOCIAL_SIGNUP, PASSWORD_RESET, PASSWORD_CHANGE, WITHDRAW가 같다. 발송 201에는 없다.")
    private final String verificationToken;
}
