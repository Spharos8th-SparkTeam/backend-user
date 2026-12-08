package com.spark.user.user.dto.request;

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
public class UserWithdrawRequestDto {

    @NotBlank
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Schema(
            description = "현재 비밀번호. 탈퇴 DELETE에 반드시 넣는다. 응답에 포함하지 않는다.",
            accessMode = Schema.AccessMode.WRITE_ONLY,
            example = "OldPassword123!")
    private String currentPassword;

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Schema(
            description = "WITHDRAW 확인 200에서 받은 일회용 증표. "
                    + "PASSWORD_RESET 등 다른 용도 증표는 거절한다. "
                    + "로그인한 회원의 이메일과 용도가 같아야 한다. 응답에 포함하지 않는다.",
            requiredMode = Schema.RequiredMode.REQUIRED,
            accessMode = Schema.AccessMode.WRITE_ONLY,
            example = "example-verification-token")
    private String verificationToken;
}
