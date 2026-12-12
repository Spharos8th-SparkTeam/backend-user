package com.spark.user.account.dto.request;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class AccountCreateRequestDto {

    @NotBlank
    @Size(max = 100)
    private String holderName;

    @NotBlank
    @Size(max = 100)
    private String bankName;

    @NotBlank
    @Size(max = 20)
    private String bankCode;

    @NotBlank
    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Schema(
            description = "사용하지 말 것. 이 값을 보내도 저장하지 않고 응답에도 넣지 않는다.",
            deprecated = true,
            accessMode = Schema.AccessMode.WRITE_ONLY)
    private String accountNumber;

    @NotNull
    private Boolean defaultAccount;
}
