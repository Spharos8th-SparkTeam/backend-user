package com.spark.user.auth.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class AuthSocialSignupRequestDto {

    @NotBlank
    @Pattern(regexp = "GOOGLE")
    @Schema(description = "이번 구현은 GOOGLE만 받는다.", example = "GOOGLE")
    private String provider;

    @NotBlank
    @Size(max = 4096)
    @Schema(
            description = "Next.js 서버가 전달한 Google ID 토큰. sub는 이 토큰에서만 읽는다.",
            example = "example-google-id-token")
    private String idToken;

    @Email
    @Size(max = 254)
    @Schema(
            description = "화면이 보여 준 주소. 신뢰된 Google 이메일이 있으면 저장 주소는 토큰의 이메일이고, "
                    + "이 값이 있으면 그 주소와 같아야 한다. 자체 확인이 필요할 때만 SOCIAL_SIGNUP 증표를 찾는 키다.",
            example = "user@example.com")
    private String email;

    @Size(max = 128)
    @Schema(
            description = "이메일 자체 확인이 필요할 때만 받는 SOCIAL_SIGNUP 확인 200의 일회용 증표. "
                    + "신뢰된 Google 이메일 가입에는 없다. SIGNUP, 비밀번호 변경, 탈퇴 증표는 쓸 수 없다.",
            example = "example-verification-token")
    private String verificationToken;

    @NotBlank
    @Pattern(regexp = "ko|en|ja|zh-CN|zh-TW")
    private String preferredLanguage;

    @NotEmpty
    @Valid
    private List<@NotNull TermsAgreementRequestDto> agreements;
}
