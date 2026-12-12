package com.spark.user.address.controller;

import com.spark.user.address.dto.request.AddressCreateRequestDto;
import com.spark.user.address.dto.request.AddressUpdateRequestDto;
import com.spark.user.address.dto.response.AddressResponseDto;
import com.spark.user.address.service.AddressService;
import com.spark.user.common.config.SwaggerConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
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

    private static final String EXAMPLE_FIELDS =
            "\"recipientName\":\"Alex Kim\",\"phoneNumber\":\"+1 512 555 0100\","
                    + "\"addressLine\":\"123 Main St\",\"addressDetail\":\"Apt 4\","
                    + "\"city\":\"Austin\",\"adminArea\":\"TX\",\"postcode\":\"78701\","
                    + "\"country\":\"US\",\"defaultAddress\":true";

    private static final String EXAMPLE_WITHOUT_DETAIL =
            "{\"recipientName\":\"Alex Kim\",\"phoneNumber\":\"+1 512 555 0100\","
                    + "\"addressLine\":\"123 Main St\",\"city\":\"Austin\",\"adminArea\":\"TX\","
                    + "\"postcode\":\"78701\",\"country\":\"US\",\"defaultAddress\":true}";

    private static final String STORED_EXAMPLE =
            "{\"addressId\":\"22222222-2222-4222-8222-222222222222\","
                    + "\"userId\":\"11111111-1111-4111-8111-111111111111\","
                    + EXAMPLE_FIELDS
                    + "}";

    private final AddressService addressService;

    @GetMapping
    @Operation(summary = "배송지 목록 조회", description = "로그인한 회원의 삭제되지 않은 배송지 배열을 반환한다.")
    @ApiResponse(
            responseCode = "200",
            content = @Content(
                    mediaType = "application/json",
                    schema = @Schema(implementation = AddressResponseDto.class),
                    examples = @ExampleObject(name = "목록", value = "[" + STORED_EXAMPLE + "]")))
    public List<AddressResponseDto> getAddresses(@PathVariable UUID userId) {
        return addressService.getAddresses(userId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(
            summary = "배송지 등록",
            description = "로그인한 회원의 배송지를 저장한다. 기본 배송지는 회원당 하나다. "
                    + "addressDetail을 빼거나 공백이면 null로 저장한다. "
                    + "country는 영문 2자를 대문자로 저장하며 US만 받지 않는다. "
                    + "adminArea는 두 글자 코드만 허용하지 않는다. "
                    + "postcode는 국가별 정규식을 두지 않는다. 전화번호 형식은 검사하지 않는다.")
    @ApiResponse(
            responseCode = "201",
            content = @Content(
                    mediaType = "application/json",
                    schema = @Schema(implementation = AddressResponseDto.class),
                    examples = @ExampleObject(name = "등록", value = STORED_EXAMPLE)))
    public AddressResponseDto createAddress(
            @PathVariable UUID userId,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = AddressCreateRequestDto.class),
                            examples = {
                                    @ExampleObject(
                                            name = "거리 주소 2 있음",
                                            value = "{" + EXAMPLE_FIELDS + "}"),
                                    @ExampleObject(
                                            name = "거리 주소 2 없음",
                                            description = "addressDetail을 빼면 null로 저장한다.",
                                            value = EXAMPLE_WITHOUT_DETAIL)
                            }))
            @Valid @RequestBody AddressCreateRequestDto request) {
        return addressService.createAddress(userId, request);
    }

    @PatchMapping("/{addressId}")
    @Operation(
            summary = "배송지 수정",
            description = "로그인한 회원의 배송지만 수정한다. 요청에 없는 필드는 유지한다. "
                    + "addressDetail에 빈 문자열을 보내면 null로 지운다. "
                    + "city, adminArea, country, postcode의 공백은 400/4000이다. "
                    + "기본 배송지로 지정하면 기존 기본 배송지는 해제한다. 응답은 수정된 배송지다.")
    @ApiResponse(
            responseCode = "200",
            content = @Content(
                    mediaType = "application/json",
                    schema = @Schema(implementation = AddressResponseDto.class),
                    examples = @ExampleObject(name = "수정", value = STORED_EXAMPLE)))
    public AddressResponseDto updateAddress(
            @PathVariable UUID userId,
            @PathVariable UUID addressId,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = AddressUpdateRequestDto.class),
                            examples = @ExampleObject(name = "수정", value = "{" + EXAMPLE_FIELDS + "}")))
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
