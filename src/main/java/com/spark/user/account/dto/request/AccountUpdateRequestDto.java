package com.spark.user.account.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor(onConstructor_ = @JsonCreator)
public class AccountUpdateRequestDto {

    @Size(max = 100)
    private String holderName;

    @Size(max = 100)
    private String bankName;

    @Size(max = 20)
    private String bankCode;

    @JsonProperty(access = JsonProperty.Access.WRITE_ONLY)
    @Schema(
            description = "바꿀 계좌번호. 생략하면 기존 암호문을 유지한다. 응답에는 포함하지 않는다.",
            accessMode = Schema.AccessMode.WRITE_ONLY)
    private String accountNumber;

    private Boolean defaultAccount;
}
