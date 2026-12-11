package com.spark.user.address.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

import java.util.UUID;

@Getter
@Builder
public class AddressResponseDto {

    private final UUID addressId;
    private final UUID userId;

    @Schema(example = "Alex Kim")
    private final String recipientName;

    @Schema(example = "+1 512 555 0100")
    private final String phoneNumber;

    @Schema(example = "123 Main St")
    private final String addressLine;

    @Schema(description = "거리 주소 2. 없으면 null.", example = "Apt 4")
    private final String addressDetail;

    @Schema(example = "Austin")
    private final String city;

    @Schema(example = "TX")
    private final String adminArea;

    @Schema(example = "78701")
    private final String postcode;

    @Schema(description = "영문 2자 대문자.", example = "US")
    private final String country;

    @Schema(example = "true")
    private final Boolean defaultAddress;
}
