package com.spark.user.payout.controller;

import com.spark.user.common.config.SwaggerConfig;
import com.spark.user.common.error.ErrorResponseDto;
import com.spark.user.payout.dto.response.PayoutAccountInternalResponseDto;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/internal/api/v1/users/{userId}/payout-account")
@RequiredArgsConstructor
@Tag(name = "정산 계좌 내부 조회", description = "다른 서비스가 정산 가능 여부와 Stripe 계정 ID를 조회한다")
@SecurityRequirement(name = SwaggerConfig.SERVICE_AUTH)
public class PayoutAccountInternalController {

    private final PayoutOnboardingService payoutOnboardingService;

    @GetMapping
    @Operation(
            summary = "정산 계좌 내부 조회",
            description = "브라우저 로그인 Bearer로는 열리지 않는다. X-Service-Token만 받는다. "
                    + "경로의 userId가 호출 서비스의 로그인 회원과 달라도 된다. "
                    + "member_stripe_account에 행이 없으면 Stripe를 호출하지 않고 "
                    + "registrationStatus는 UNREGISTERED, stripeAccountId는 null이다. "
                    + "행이 있으면 Stripe GET /v1/accounts/{id}만 본다. "
                    + "COMPLETE는 detailsSubmitted, payoutsEnabled이고 currentlyDue가 없을 때다. "
                    + "아니면 INCOMPLETE다. "
                    + "holderName, bankName, last4는 그 응답에만 넣고 DB에 저장하지 않는다. "
                    + "Stripe가 값을 주지 않으면 null이다. 계좌번호는 저장하지 않고 응답에도 없다. "
                    + "조회에 실패하면 502/5020이며 완료로 두지 않는다. "
                    + "토큰이 없으면 401/4106이다.")
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "매핑 없음은 UNREGISTERED. 있으면 Stripe 조회 결과와 계정 ID.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = PayoutAccountInternalResponseDto.class),
                            examples = {
                                    @ExampleObject(
                                            name = "UNREGISTERED",
                                            summary = "매핑 없음",
                                            description = "Stripe를 호출하지 않는다. stripeAccountId는 null이다.",
                                            value = "{\"userId\":\"11111111-1111-4111-8111-111111111111\","
                                                    + "\"registrationStatus\":\"UNREGISTERED\","
                                                    + "\"stripeAccountId\":null,\"holderName\":null,"
                                                    + "\"bankName\":null,\"last4\":null}"),
                                    @ExampleObject(
                                            name = "INCOMPLETE",
                                            summary = "Stripe 미완료",
                                            description = "계정 ID는 매핑 값이다. 화면 값이 없으면 null이다.",
                                            value = "{\"userId\":\"11111111-1111-4111-8111-111111111111\","
                                                    + "\"registrationStatus\":\"INCOMPLETE\","
                                                    + "\"stripeAccountId\":\"acct_example\","
                                                    + "\"holderName\":null,\"bankName\":null,\"last4\":null}"),
                                    @ExampleObject(
                                            name = "COMPLETE",
                                            summary = "Stripe 완료",
                                            description = "예금주, 은행명, last4는 응답에만 있다.",
                                            value = "{\"userId\":\"11111111-1111-4111-8111-111111111111\","
                                                    + "\"registrationStatus\":\"COMPLETE\","
                                                    + "\"stripeAccountId\":\"acct_example\","
                                                    + "\"holderName\":\"홍길동\",\"bankName\":\"예시은행\","
                                                    + "\"last4\":\"6789\"}")
                            })),
            @ApiResponse(
                    responseCode = "401",
                    description = "서비스 토큰 없음 또는 불일치 4106. 브라우저 로그인 4103이 아니다.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = @ExampleObject(
                                    name = "서비스 인증 필요",
                                    value = "{\"timestamp\":\"2026-12-09 00:00:00.000\",\"status\":401,"
                                            + "\"code\":4106,\"message\":\"서비스 인증이 필요합니다.\"}"))),
            @ApiResponse(
                    responseCode = "502",
                    description = "Stripe 조회 실패 또는 설정 없음 5020. 완료로 두지 않는다.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = @ExampleObject(
                                    name = "조회 실패",
                                    value = "{\"timestamp\":\"2026-12-09 00:00:00.000\",\"status\":502,"
                                            + "\"code\":5020,"
                                            + "\"message\":\"정산 계좌 온보딩을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.\"}")))
    })
    public PayoutAccountInternalResponseDto getPayoutAccount(@PathVariable UUID userId) {
        return payoutOnboardingService.getPayoutAccount(userId);
    }
}
