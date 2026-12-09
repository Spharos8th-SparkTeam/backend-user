package com.spark.user.email.dto.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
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
public class EmailVerificationRequestDto {

    @NotBlank
    @Email
    @Size(max = 254)
    @Schema(example = "user@example.com")
    private String email;

    @NotBlank
    @Pattern(regexp = "SIGNUP|SOCIAL_SIGNUP|PASSWORD_RESET|PASSWORD_CHANGE|WITHDRAW")
    @Schema(
            description = "SIGNUP, SOCIAL_SIGNUP, PASSWORD_RESET, PASSWORD_CHANGE, WITHDRAW를 처리한다. "
                    + "확인이 성공하면 용도별 일회용 verificationToken을 준다. "
                    + "SOCIAL_SIGNUP 증표는 소셜 가입에서만 쓰고 SIGNUP 증표와 바꿔 쓸 수 없다.",
            example = "SIGNUP")
    private String purpose;

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Schema(
            description = "인증번호. 확인 요청에만 넣고 응답에는 포함하지 않는다.",
            accessMode = Schema.AccessMode.WRITE_ONLY)
    private String verificationCode;

    // 필드가 없으면 발송이다. 빈 문자열과 공백도 확인으로 보고, 6자리가 아니면 거절한다.
    public boolean confirmationRequested() {
        return verificationCode != null;
    }
}
