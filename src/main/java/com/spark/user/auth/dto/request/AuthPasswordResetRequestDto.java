package com.spark.user.auth.dto.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class AuthPasswordResetRequestDto {

    @NotBlank
    @Email
    @Size(max = 254)
    private String email;

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Schema(
            description = "PASSWORD_RESET 확인 200에서 받은 일회용 증표. "
                    + "이메일 또는 용도가 다르거나 이미 쓰면 비밀번호를 바꾸지 않는다. 응답에 포함하지 않는다.",
            accessMode = Schema.AccessMode.WRITE_ONLY,
            example = "example-verification-token")
    private String verificationToken;

    @NotBlank
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Schema(
            description = "새 비밀번호. 가입과 같이 10~20자이며 숫자, 영문 대문자, 영문 소문자, "
                    + "특수문자(! ~ - * ^) 중 3종류 이상이어야 한다. "
                    + "UTF-8 72바이트를 넘으면 거절한다. 응답에 포함하지 않는다.",
            accessMode = Schema.AccessMode.WRITE_ONLY)
    private String password;
}
