package com.spark.user.address.controller;

import com.spark.user.address.dto.request.AddressCreateRequestDto;
import com.spark.user.address.dto.request.AddressUpdateRequestDto;
import com.spark.user.address.dto.response.AddressResponseDto;
import com.spark.user.address.service.AddressService;
import com.spark.user.common.config.SwaggerConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/users/{userId}/address")
@RequiredArgsConstructor
@Tag(name = "배송지", description = "회원 배송지")
@SecurityRequirement(name = SwaggerConfig.BEARER_AUTH)
public class AddressController {

    private final AddressService addressService;

    @GetMapping
    @Operation(
            summary = "배송지 목록 조회",
            description = "로그인한 회원의 삭제되지 않은 배송지 배열을 반환한다.")
    public List<AddressResponseDto> getAddresses(@PathVariable UUID userId) {
        return addressService.getAddresses(userId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(
            summary = "배송지 등록",
            description = "로그인한 회원의 배송지를 저장한다. 기본 배송지는 회원당 하나다.")
    public AddressResponseDto createAddress(
            @PathVariable UUID userId,
            @Valid @RequestBody AddressCreateRequestDto request) {
        return addressService.createAddress(userId, request);
    }

    @PatchMapping("/{addressId}")
    @Operation(
            summary = "배송지 수정",
            description = "로그인한 회원의 배송지만 수정한다. 요청에 없는 필드는 유지한다. "
                    + "기본 배송지로 지정하면 기존 기본 배송지는 해제한다. 응답은 수정된 배송지다.")
    public AddressResponseDto updateAddress(
            @PathVariable UUID userId,
            @PathVariable UUID addressId,
            @Valid @RequestBody AddressUpdateRequestDto request) {
        return addressService.updateAddress(userId, addressId, request);
    }

    @DeleteMapping("/{addressId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(
            summary = "배송지 삭제",
            description = "로그인한 회원의 배송지를 삭제한다. 기본 배송지는 거절한다. 성공 본문은 없다.")
    public void deleteAddress(@PathVariable UUID userId, @PathVariable UUID addressId) {
        addressService.deleteAddress(userId, addressId);
    }
}
