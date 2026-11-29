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
            description = "SIGNUP 인증 확인에서 받은 일회용 증표. 없거나 최신 챌린지와 다르면 가입하지 않는다.",
            requiredMode = Schema.RequiredMode.REQUIRED,
            example = "example-verification-token")
    private String verificationToken;

    @NotBlank
    @Size(max = 30)
    private String nickname;

    @NotBlank
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Schema(
            description = "비밀번호. UTF-8 기준 72바이트를 넘으면 거절한다. "
                    + "글자 수와 문자 조합 규칙은 아직 정하지 않았다. 응답에 포함하지 않는다.",
            accessMode = Schema.AccessMode.WRITE_ONLY)
    private String password;

    @NotBlank
    @Pattern(regexp = "ko|en|ja|zh-CN|zh-TW")
    private String preferredLanguage;

    @NotEmpty
    @Valid
    private List<@NotNull TermsAgreementRequestDto> agreements;
}
