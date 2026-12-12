package com.spark.user.user.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
public class UserWithdrawRequestDto {

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Schema(
            description = "이메일 회원의 현재 비밀번호. member_credential이 있으면 필수다. "
                    + "Google 소셜 전용(비밀번호 행 없음)은 넣지 않고 idToken으로 재인증한다. "
                    + "응답에 포함하지 않는다.",
            accessMode = Schema.AccessMode.WRITE_ONLY,
            example = "OldPassword123!")
    private String currentPassword;

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Schema(
            description = "WITHDRAW 확인 200에서 받은 일회용 증표. "
                    + "PASSWORD_RESET 등 다른 용도 증표는 거절한다. "
                    + "로그인한 회원의 이메일과 용도가 같아야 한다. "
                    + "이메일 회원과 소셜 전용 모두 필수다. 응답에 포함하지 않는다.",
            requiredMode = Schema.RequiredMode.REQUIRED,
            accessMode = Schema.AccessMode.WRITE_ONLY,
            example = "example-verification-token")
    private String verificationToken;

    @Size(max = 4096)
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Schema(
            description = "Google ID 토큰. 소셜 전용 탈퇴의 재인증이다. "
                    + "서명, 발급자, audience, 만료를 검증하고 sub가 해당 회원의 GOOGLE 연결과 같을 때만 탈퇴한다. "
                    + "이메일 회원은 currentPassword를 쓰고 이 필드는 쓰지 않는다. 응답에 포함하지 않는다.",
            accessMode = Schema.AccessMode.WRITE_ONLY,
            example = "example-google-id-token")
    private String idToken;

    public UserWithdrawRequestDto(String currentPassword, String verificationToken) {
        this(currentPassword, verificationToken, null);
    }

    @JsonCreator
    public UserWithdrawRequestDto(
            @JsonProperty("currentPassword") String currentPassword,
            @JsonProperty("verificationToken") String verificationToken,
            @JsonProperty("idToken") String idToken) {
        this.currentPassword = currentPassword;
        this.verificationToken = verificationToken;
        this.idToken = idToken;
    }
}
