package com.spark.user.address.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor(onConstructor_ = @JsonCreator)
public class AddressUpdateRequestDto {

    @Schema(description = "수령인. 없으면 유지. 최대 100자.", example = "Alex Kim")
    @Size(max = 100)
    private String recipientName;

    @Schema(description = "전화번호. 없으면 유지. 최대 30자. 형식은 검사하지 않는다.", example = "+1 512 555 0100")
    @Size(max = 30)
    private String phoneNumber;

    @Schema(description = "거리 주소 1. 없으면 유지. 최대 255자.", example = "123 Main St")
    @Size(max = 255)
    private String addressLine;

    @Schema(description = "거리 주소 2. 없으면 유지. 빈 문자열이면 null. 최대 150자.", example = "Apt 4")
    @Size(max = 150)
    private String addressDetail;

    @Schema(description = "도시. 없으면 유지. 공백은 400/4000. 최대 100자.", example = "Austin")
    @Size(max = 100)
    private String city;

    @Schema(description = "행정구역. 없으면 유지. 공백은 400/4000. 최대 50자. 두 글자만 허용하지 않는다.", example = "TX")
    @Size(max = 50)
    private String adminArea;

    @Schema(description = "우편번호. 없으면 유지. 공백은 400/4000. 최대 20자. 국가별 정규식은 없다.", example = "78701")
    @Size(max = 20)
    private String postcode;

    @Schema(description = "국가. 없으면 유지. 공백은 400/4000. 영문 2자를 대문자로 저장한다.", example = "US")
    @Size(max = 2)
    private String country;

    private Boolean defaultAddress;
}
