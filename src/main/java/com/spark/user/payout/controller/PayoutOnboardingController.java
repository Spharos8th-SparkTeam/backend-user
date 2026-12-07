package com.spark.user.payout.controller;

import com.spark.user.common.config.SwaggerConfig;
import com.spark.user.common.error.ErrorResponseDto;
import com.spark.user.payout.dto.response.PayoutAccountStatusResponseDto;
import com.spark.user.payout.dto.response.PayoutOnboardingLinkResponseDto;
import com.spark.user.payout.service.PayoutOnboardingService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/users/{userId}/payout-account")
@RequiredArgsConstructor
@Tag(name = "정산 계좌 온보딩", description = "이미 연결된 Stripe 계정의 호스팅 온보딩")
@SecurityRequirement(name = SwaggerConfig.BEARER_AUTH)
public class PayoutOnboardingController {

    private final PayoutOnboardingService payoutOnboardingService;

    @GetMapping("/status")
    @Operation(
            summary = "정산 계좌 온보딩 상태 조회",
            description = "로그인한 회원의 userId만 받는다. Stripe 계정 ID는 서버 매핑에서 조회한다. "
                    + "회원 원장이 없으면 404/4200이다. 매핑이 없으면 200 UNREGISTERED다. "
                    + "INCOMPLETE와 COMPLETE는 Stripe 계정 조회 결과만 반영한다. "
                    + "조회에 실패하면 502/5020이며 완료로 두지 않는다.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "매핑 없음은 UNREGISTERED. 있으면 Stripe 조회 결과."),
            @ApiResponse(
                    responseCode = "401",
                    description = "로그인 필요 4103. 만료 4104. 토큰 오류 4105.",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "다른 회원 4300.",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "회원 원장 없음 4200. 매핑 없음은 이 응답이 아니다.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = @ExampleObject(
                                    name = "회원 없음",
                                    value = "{\"timestamp\":\"2026-12-07 00:00:00.000\",\"status\":404,"
                                            + "\"code\":4200,\"message\":\"회원 정보를 찾을 수 없습니다.\"}"))),
            @ApiResponse(
                    responseCode = "502",
                    description = "Stripe 조회 실패 또는 설정 없음 5020. 완료로 두지 않는다.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = @ExampleObject(
                                    name = "조회 실패",
                                    value = "{\"timestamp\":\"2026-12-07 00:00:00.000\",\"status\":502,"
                                            + "\"code\":5020,"
                                            + "\"message\":\"정산 계좌 온보딩을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.\"}")))
    })
    public PayoutAccountStatusResponseDto getStatus(@PathVariable UUID userId) {
        return payoutOnboardingService.getStatus(userId);
    }

    @PostMapping("/onboarding-link")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(
            summary = "정산 계좌 온보딩 링크 발급",
            description = "로그인한 회원의 userId만 받는다. 요청 본문은 받지 않는다. "
                    + "이미 매핑된 Stripe 계정으로 호스팅 온보딩 링크를 발급한다. "
                    + "회원 원장이 없으면 404/4200이다. 매핑이 없으면 404/4201이다. "
                    + "발급에 실패하면 502/5020이다. 만료되면 같은 회원이 다시 발급받는다.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "이동할 URL과 만료 시각. 계정 ID는 없다."),
            @ApiResponse(
                    responseCode = "401",
                    description = "로그인 필요 4103. 만료 4104. 토큰 오류 4105.",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "다른 회원 4300.",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "회원 원장 없음 4200. 매핑 없음 4201.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = {
                                    @ExampleObject(
                                            name = "회원 없음",
                                            value = "{\"timestamp\":\"2026-12-07 00:00:00.000\",\"status\":404,"
                                                    + "\"code\":4200,\"message\":\"회원 정보를 찾을 수 없습니다.\"}"),
                                    @ExampleObject(
                                            name = "매핑 없음",
                                            value = "{\"timestamp\":\"2026-12-07 00:00:00.000\",\"status\":404,"
                                                    + "\"code\":4201,\"message\":\"정산 계좌가 등록되어 있지 않습니다.\"}")
                            })),
            @ApiResponse(
                    responseCode = "502",
                    description = "Stripe 발급 실패 또는 설정 없음 5020.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = @ExampleObject(
                                    name = "발급 실패",
                                    value = "{\"timestamp\":\"2026-12-07 00:00:00.000\",\"status\":502,"
                                            + "\"code\":5020,"
                                            + "\"message\":\"정산 계좌 온보딩을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.\"}")))
    })
    public PayoutOnboardingLinkResponseDto createOnboardingLink(@PathVariable UUID userId) {
        return payoutOnboardingService.createOnboardingLink(userId);
    }
}
