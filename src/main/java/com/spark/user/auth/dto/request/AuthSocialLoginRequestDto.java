package com.spark.user.auth.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class AuthSocialLoginRequestDto {

    @NotBlank
    @Pattern(regexp = "GOOGLE")
    @Schema(description = "이번 구현은 GOOGLE만 받는다.", example = "GOOGLE")
    private String provider;

    @NotBlank
    @Size(max = 4096)
    @Schema(
            description = "Next.js 서버가 전달한 Google ID 토큰. 서명, 발급자, audience, 만료를 검증하고 sub를 계정 키로 쓴다. "
                    + "providerUserId, email, 이름은 인증 근거로 쓰지 않는다.",
            example = "example-google-id-token")
    private String idToken;
}
