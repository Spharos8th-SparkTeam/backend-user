package com.spark.user.auth.dto.response;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.common.error.SocialSignupRequiredException;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
public class SocialSignupRequiredResponseDto {

    @JsonFormat(pattern = "yyyy-MM-dd HH:mm:ss.SSS")
    private final LocalDateTime timestamp;

    private final int status;

    private final int code;

    private final String message;

    @Schema(description = "Google이 검증한 이메일. 없거나 검증되지 않았으면 null이고 화면에서 입력받는다.", nullable = true)
    private final String email;

    @Schema(description = "true면 이메일을 직접 입력한다. false면 email을 읽기 전용으로 보여준다.")
    private final boolean emailInputRequired;

    @Schema(description = "true면 SOCIAL_SIGNUP 이메일 인증이 필요하다. false면 인증번호 없이 약관 동의 후 가입한다.")
    private final boolean emailVerificationRequired;

    public SocialSignupRequiredResponseDto(SocialSignupRequiredException exception) {
        ErrorCode errorCode = ErrorCode.SOCIAL_SIGNUP_REQUIRED;
        this.timestamp = LocalDateTime.now();
        this.status = errorCode.getHttpStatus();
        this.code = errorCode.getCode();
        this.message = errorCode.getMessage();
        this.email = exception.getEmail();
        this.emailInputRequired = exception.isEmailInputRequired();
        this.emailVerificationRequired = exception.isEmailVerificationRequired();
    }
}
