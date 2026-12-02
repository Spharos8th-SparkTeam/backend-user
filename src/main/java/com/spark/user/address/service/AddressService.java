package com.spark.user.address.service;

import com.spark.user.address.dto.request.AddressCreateRequestDto;
import com.spark.user.address.dto.response.AddressResponseDto;
import com.spark.user.auth.CurrentMember;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class AddressService {

    private final CurrentMember currentMember;

    public AddressService(CurrentMember currentMember) {
        this.currentMember = currentMember;
    }

    // TODO: 배송지 조회 구현. 조회 전에는 본인 경로만 통과한다.
    public AddressResponseDto getAddress(UUID userId) {
        currentMember.requireOwnUser(userId);
        return AddressResponseDto.builder()
                .userId(userId)
                .build();
    }

    // TODO: 배송지 저장 구현. 저장 전에는 본인 경로만 통과한다.
    public AddressResponseDto createAddress(UUID userId, AddressCreateRequestDto request) {
        currentMember.requireOwnUser(userId);
        return AddressResponseDto.builder()
                .addressId(UUID.randomUUID())
                .userId(userId)
                .recipientName(request.getRecipientName())
                .phoneNumber(request.getPhoneNumber())
                .addressLine(request.getAddressLine())
                .addressDetail(request.getAddressDetail())
                .postcode(request.getPostcode())
                .defaultAddress(request.getDefaultAddress())
                .build();
    }
}
