package com.spark.user.auth.dto.request;

import com.fasterxml.jackson.annotation.JsonProperty;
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
public class AuthSignupRequestDto {

    @NotBlank
    @Email
    @Size(max = 254)
    private String email;

    @Schema(
            description = "SIGNUP 인증 확인 200에서 받은 일회용 증표. 발송 201에는 없다. "
                    + "없거나 최신 챌린지와 다르면 가입하지 않는다.",
            requiredMode = Schema.RequiredMode.REQUIRED,
            example = "example-verification-token")
    private String verificationToken;

    @NotBlank
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Schema(
            description = "신규 이메일 가입 비밀번호. 10~20자이며 숫자, 영문 대문자, 영문 소문자, "
                    + "특수문자(! ~ - * ^) 중 3종류 이상이어야 한다. "
                    + "UTF-8 기준 72바이트를 넘으면 거절한다. 응답에 포함하지 않는다. "
                    + "재설정·변경의 새 비밀번호도 같은 규칙이다. 로그인과 현재 비밀번호에는 적용하지 않는다.",
            accessMode = Schema.AccessMode.WRITE_ONLY,
            example = "Password123!")
    private String password;

    @NotBlank
    @Pattern(regexp = "ko|en|ja|zh-CN|zh-TW")
    private String preferredLanguage;

    @NotEmpty
    @Valid
    private List<@NotNull TermsAgreementRequestDto> agreements;
}
