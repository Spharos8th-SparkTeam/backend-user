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
    @Schema(description = "새 비밀번호. 응답에 포함하지 않는다.", accessMode = Schema.AccessMode.WRITE_ONLY)
    private String password;
}
