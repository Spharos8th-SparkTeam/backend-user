package com.spark.user.address.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor(onConstructor_ = @JsonCreator)
public class AddressCreateRequestDto {

    @Schema(description = "수령인. 필수. 최대 100자.", example = "Alex Kim")
    @NotBlank
    @Size(max = 100)
    private String recipientName;

    @Schema(description = "전화번호. 필수. 최대 30자. 형식은 검사하지 않는다.", example = "+1 512 555 0100")
    @NotBlank
    @Size(max = 30)
    private String phoneNumber;

    @Schema(description = "거리 주소 1. 필수. 최대 255자.", example = "123 Main St")
    @NotBlank
    @Size(max = 255)
    private String addressLine;

    @Schema(description = "거리 주소 2. 아파트, 스위트. 선택. 최대 150자. 없거나 공백이면 null.", example = "Apt 4")
    @Size(max = 150)
    private String addressDetail;

    @Schema(description = "도시. 필수. 최대 100자.", example = "Austin")
    @NotBlank
    @Size(max = 100)
    private String city;

    @Schema(
            description = "미국은 주, 한국은 시·도. 필수. 최대 50자. 두 글자 코드만 허용하지 않는다.",
            example = "TX")
    @NotBlank
    @Size(max = 50)
    private String adminArea;

    @Schema(description = "우편번호. 필수. 최대 20자. 국가별 정규식은 없다.", example = "78701")
    @NotBlank
    @Size(max = 20)
    private String postcode;

    @Schema(description = "국가. 영문 2자. 필수. 저장 전 대문자. US만 허용하지 않는다.", example = "US")
    @NotBlank
    @Pattern(regexp = "[A-Za-z]{2}")
    private String country;

    @Schema(example = "true")
    @NotNull
    private Boolean defaultAddress;
}
