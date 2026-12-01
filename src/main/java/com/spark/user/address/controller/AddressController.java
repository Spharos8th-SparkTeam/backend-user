package com.spark.user.address.controller;

import com.spark.user.address.dto.request.AddressCreateRequestDto;
import com.spark.user.address.dto.response.AddressResponseDto;
import com.spark.user.address.service.AddressService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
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
public class AddressController {

    private final AddressService addressService;

    @GetMapping
    @Operation(
            summary = "배송지 목록 조회",
            description = "삭제되지 않은 배송지 배열을 반환한다. JWT 본인 확인은 로그인(#7) 머지 후 연결한다.")
    public List<AddressResponseDto> getAddresses(@PathVariable UUID userId) {
        return addressService.getAddresses(userId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(
            summary = "배송지 등록",
            description = "회원 배송지를 저장한다. 기본 배송지는 회원당 하나다. "
                    + "JWT 본인 확인은 로그인(#7) 머지 후 연결한다.")
    public AddressResponseDto createAddress(
            @PathVariable UUID userId,
            @Valid @RequestBody AddressCreateRequestDto request) {
        return addressService.createAddress(userId, request);
    }
}
