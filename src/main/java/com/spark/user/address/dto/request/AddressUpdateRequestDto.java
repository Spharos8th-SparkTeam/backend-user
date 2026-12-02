package com.spark.user.address.dto.request;

import com.fasterxml.jackson.annotation.JsonCreator;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Getter
@NoArgsConstructor
@AllArgsConstructor(onConstructor_ = @JsonCreator)
public class AddressUpdateRequestDto {

    @Size(max = 100)
    private String recipientName;

    @Size(max = 30)
    private String phoneNumber;

    @Size(max = 255)
    private String addressLine;

    @Size(max = 150)
    private String addressDetail;

    @Size(max = 20)
    private String postcode;

    private Boolean defaultAddress;
}
