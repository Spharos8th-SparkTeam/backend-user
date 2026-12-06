package com.spark.user.auth.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor(onConstructor_ = @JsonCreator)
public class AuthPasswordUpdateRequestDto {

    @NotBlank
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Schema(description = "현재 비밀번호. 응답에 포함하지 않는다.", accessMode = Schema.AccessMode.WRITE_ONLY)
    private String currentPassword;

    @NotBlank
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Schema(
            description = "새 비밀번호. 가입 10~20자 규칙은 적용하지 않는다. "
                    + "UTF-8 72바이트를 넘으면 거절한다. 응답에 포함하지 않는다.",
            accessMode = Schema.AccessMode.WRITE_ONLY)
    private String password;

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Schema(
            description = "PASSWORD_CHANGE 확인 200에서 받은 일회용 증표. "
                    + "로그인한 회원의 이메일과 용도가 같아야 한다. 응답에 포함하지 않는다.",
            accessMode = Schema.AccessMode.WRITE_ONLY,
            example = "example-verification-token")
    private String verificationToken;
}
