package com.spark.user.user.controller;

import com.spark.user.common.config.SwaggerConfig;
import com.spark.user.common.error.ErrorResponseDto;
import com.spark.user.user.dto.request.UserUpdateRequestDto;
import com.spark.user.user.dto.request.UserWithdrawRequestDto;
import com.spark.user.user.dto.response.PublicProfileResponseDto;
import com.spark.user.user.dto.response.UserResponseDto;
import com.spark.user.user.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
@Tag(name = "회원", description = "회원 프로필")
public class UserController {

    private final UserService userService;

    @GetMapping("/{userId}")
    @SecurityRequirement(name = SwaggerConfig.BEARER_AUTH)
    @Operation(
            summary = "회원 조회",
            description = "로그인 200의 userId와 Authorization을 쓴다. "
                    + "토큰의 회원 UUID와 경로 userId가 같을 때만 저장된 프로필을 반환한다. "
                    + "토큰이 없으면 401이고, 다른 회원이면 403이다.")
    public UserResponseDto getUser(@PathVariable UUID userId) {
        return userService.getUser(userId);
    }

    @GetMapping("/{userId}/public-profile")
    @Operation(
            summary = "판매자 공개 프로필 조회",
            description = "로그인하지 않아도 호출한다. Swagger Authorize는 비우고 요청 본문은 보내지 않는다. "
                    + "경로 userId는 회원 UUID다. "
                    + "ACTIVE 회원만 200이고 본문은 userId, nickname, profileImageKey 세 필드다. "
                    + "사진이 없으면 profileImageKey는 null이다. "
                    + "없는 회원, 정지 회원, 탈퇴 회원은 같은 404다. "
                    + "이메일, 상점 소개, 거래 건수, 평점, 후기는 반환하지 않는다. "
                    + "본인 조회 GET /api/v1/users/{userId}와 프로필 수정, 탈퇴는 토큰이 필요하다.")
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "ACTIVE 회원의 공개 프로필이다. Authorize와 요청 본문은 없다.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = PublicProfileResponseDto.class),
                            examples = {
                                    @ExampleObject(
                                            name = "사진 없음",
                                            summary = "비로그인 조회, 사진 없음",
                                            description = "Authorize를 비우고 GET만 실행한다. profileImageKey는 null이다.",
                                            value = "{\"userId\":\"11111111-1111-4111-8111-111111111111\","
                                                    + "\"nickname\":\"respark\",\"profileImageKey\":null}"),
                                    @ExampleObject(
                                            name = "사진 있음",
                                            summary = "비로그인 조회, 사진 있음",
                                            description = "Authorize를 비우고 GET만 실행한다.",
                                            value = "{\"userId\":\"11111111-1111-4111-8111-111111111111\","
                                                    + "\"nickname\":\"respark\","
                                                    + "\"profileImageKey\":\"profiles/respark.png\"}")
                            })),
            @ApiResponse(
                    responseCode = "404",
                    description = "없는 회원, 정지 회원, 탈퇴 회원은 같은 본문이다.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = @ExampleObject(
                                    name = "공개 프로필 없음",
                                    value = "{\"timestamp\":\"2026-12-08 10:00:00.000\",\"status\":404,"
                                            + "\"code\":4200,\"message\":\"회원 정보를 찾을 수 없습니다.\"}")))
    })
    public PublicProfileResponseDto getPublicProfile(@PathVariable UUID userId) {
        return userService.getPublicProfile(userId);
    }

    @PatchMapping("/{userId}")
    @SecurityRequirement(name = SwaggerConfig.BEARER_AUTH)
    @Operation(
            summary = "회원 수정",
            description = "로그인한 회원의 nickname, profileImageKey, preferredLanguage를 선택적으로 저장한다. "
                    + "요청에 없는 필드는 유지한다. 토큰이 없으면 401이고, 다른 회원이면 403이다.")
    public UserResponseDto updateUser(
            @PathVariable UUID userId,
            @Valid @RequestBody UserUpdateRequestDto request) {
        return userService.updateUser(userId, request);
    }

    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SecurityRequirement(name = SwaggerConfig.BEARER_AUTH)
    @Operation(
            summary = "회원 탈퇴",
            description = "Swagger에서 이 순서대로 실행한다. "
                    + "1) POST /api/v1/auth/login 200의 Authorization에서 Bearer 뒤를 복사해 Authorize에 넣는다. "
                    + "2) POST /api/v1/email/verifications에서 예시 WITHDRAW 발송을 고른다. "
                    + "email과 purpose WITHDRAW만 보내고 verificationCode는 넣지 않는다. 성공은 201이고 증표는 없다. "
                    + "3) 같은 URL에서 예시 WITHDRAW 확인을 고른다. verificationCode만 이메일함의 6자리로 바꾼다. "
                    + "성공 200의 verificationToken만 복사한다. "
                    + "4) 이 DELETE를 연다. 경로 userId는 로그인 200의 userId다. "
                    + "verificationToken은 3번의 값이다. 성공은 204다. "
                    + "이메일 회원(member_credential 있음)은 currentPassword가 필요하다. "
                    + "Google 소셜 전용(GOOGLE 연결 있고 비밀번호 행 없음)은 currentPassword 대신 idToken이 필요하다. "
                    + "idToken의 sub가 그 회원의 GOOGLE 연결과 같을 때만 탈퇴한다. "
                    + "본인 Bearer와 WITHDRAW 확인 200의 verificationToken은 둘 다 필수다. "
                    + "성공하면 status를 WITHDRAWN으로 저장하고 withdrawnAt을 채운 뒤 증표를 한 번 소비한다. "
                    + "그 회원의 리프레시 세션도 같은 트랜잭션에서 모두 폐기한다. 실패한 탈퇴는 세션을 유지한다. "
                    + "다른 용도 증표는 400/4004이고 저장하지 않는다. "
                    + "틀린 현재 비밀번호, 또는 소셜 전용에 비밀번호만 넣은 경우는 401/4100이고 증표는 남는다. "
                    + "잘못된 idToken이거나 sub가 다르면 401/4107이고 회원 상태는 유지한다. "
                    + "Google 인증서 조회 실패는 503/5030이다. "
                    + "탈퇴 전 토큰으로 본인 조회를 하면 401/4102다. "
                    + "거래·결제·채팅 데이터 삭제와 보관 범위는 합의 전이라 회원 행과 다른 서비스 데이터는 지우지 않는다.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "탈퇴 상태를 저장하고 WITHDRAW 증표를 소비했다. 본문은 없다."),
            @ApiResponse(
                    responseCode = "400",
                    description = "WITHDRAW 확인 200 증표가 아니거나 비어 있다. 회원 상태는 바꾸지 않는다.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = @ExampleObject(
                                    name = "다른 용도 증표",
                                    value = "{\"timestamp\":\"2026-12-08 10:00:00.000\",\"status\":400,"
                                            + "\"code\":4004,\"message\":\"이메일 인증을 완료해야 합니다.\"}"))),
            @ApiResponse(
                    responseCode = "401",
                    description = "현재 비밀번호가 틀리거나, 소셜 전용 재인증이 실패하거나, 탈퇴 전 토큰으로 다시 호출했다.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = {
                                    @ExampleObject(
                                            name = "틀린 현재 비밀번호",
                                            value = "{\"timestamp\":\"2026-12-08 10:00:00.000\",\"status\":401,"
                                                    + "\"code\":4100,\"message\":\"이메일 또는 비밀번호가 올바르지 않습니다.\"}"),
                                    @ExampleObject(
                                            name = "탈퇴 전 토큰",
                                            value = "{\"timestamp\":\"2026-12-08 10:00:00.000\",\"status\":401,"
                                                    + "\"code\":4102,\"message\":\"탈퇴한 회원은 로그인할 수 없습니다.\"}"),
                                    @ExampleObject(
                                            name = "잘못된 Google 재인증",
                                            value = "{\"timestamp\":\"2026-12-08 10:00:00.000\",\"status\":401,"
                                                    + "\"code\":4107,\"message\":\"Google 로그인 정보를 확인해 주세요.\"}")
                            })),
            @ApiResponse(
                    responseCode = "503",
                    description = "Google 인증서 조회에 실패했다. 토큰이 틀렸다는 뜻이 아니고 회원 상태는 바꾸지 않는다.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = @ExampleObject(
                                    name = "Google 인증 일시 장애",
                                    value = "{\"timestamp\":\"2026-12-08 10:00:00.000\",\"status\":503,"
                                            + "\"code\":5030,\"message\":\"Google 인증을 일시적으로 사용할 수 없습니다.\"}")))
    })
    public void deleteUser(
            @PathVariable UUID userId,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = UserWithdrawRequestDto.class),
                            examples = {
                                    @ExampleObject(
                                            name = "이메일 회원 탈퇴",
                                            summary = "현재 비밀번호와 WITHDRAW 증표",
                                            description = "Authorize에 로그인 200 토큰을 넣는다. "
                                                    + "member_credential이 있는 회원이다. "
                                                    + "currentPassword는 현재 비밀번호다. "
                                                    + "verificationToken은 WITHDRAW 확인 200의 값이다. "
                                                    + "성공은 204다.",
                                            value = "{\"currentPassword\":\"OldPassword123!\","
                                                    + "\"verificationToken\":\"example-verification-token\"}"),
                                    @ExampleObject(
                                            name = "소셜 전용 탈퇴",
                                            summary = "Google 재인증과 WITHDRAW 증표",
                                            description = "비밀번호 행이 없는 Google 회원이다. "
                                                    + "currentPassword는 넣지 않는다. "
                                                    + "idToken은 Google ID 토큰이고 sub가 GOOGLE 연결과 같아야 한다. "
                                                    + "verificationToken은 WITHDRAW 확인 200의 값이다. "
                                                    + "성공은 204다.",
                                            value = "{\"idToken\":\"example-google-id-token\","
                                                    + "\"verificationToken\":\"example-verification-token\"}")
                            }))
            @Valid @RequestBody(required = false) UserWithdrawRequestDto request) {
        userService.deleteUser(userId, request);
    }
}
