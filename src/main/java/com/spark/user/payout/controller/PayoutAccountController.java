package com.spark.user.payout.controller;

import com.spark.user.common.config.SwaggerConfig;
import com.spark.user.common.error.ErrorResponseDto;
import com.spark.user.payout.dto.response.PayoutAccountResponseDto;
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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/users/{userId}/payout-accounts")
@RequiredArgsConstructor
@Tag(
        name = "정산 계좌 요약",
        description = "sync 다음에 본다. 구매는 accountId를 고르고, 정산 전달 필드는 stripeAccountId와 externalAccountId다.")
@SecurityRequirement(name = SwaggerConfig.BEARER_AUTH)
public class PayoutAccountController {

    private final PayoutOnboardingService payoutOnboardingService;

    @GetMapping
    @Operation(
            summary = "정산 계좌 요약 목록",
            description = "해당 회원의 삭제되지 않은 요약만 반환한다. Stripe를 호출하지 않는다. "
                    + "구매는 이 목록에서 accountId를 고른다. 정산 전달 필드는 stripeAccountId와 externalAccountId다. "
                    + "POST/GET /account는 사용하지 말 것. 그 경로는 410/4018이다. "
                    + "로그인 없음 401/4103, 다른 회원 403/4300.")
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "요약 배열. 없으면 빈 배열.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = PayoutAccountResponseDto.class),
                            examples = @ExampleObject(
                                    name = "복수 행",
                                    value = "[{\"accountId\":\"33333333-3333-4333-8333-333333333333\","
                                            + "\"userId\":\"11111111-1111-4111-8111-111111111111\","
                                            + "\"stripeAccountId\":\"acct_example\","
                                            + "\"externalAccountId\":\"ba_example\","
                                            + "\"holderName\":\"홍길동\",\"bankName\":\"예시은행\","
                                            + "\"bankCode\":\"004\",\"last4\":\"6789\","
                                            + "\"verificationStatus\":\"VERIFIED\",\"defaultAccount\":true},"
                                            + "{\"accountId\":\"44444444-4444-4444-8444-444444444444\","
                                            + "\"userId\":\"11111111-1111-4111-8111-111111111111\","
                                            + "\"stripeAccountId\":\"acct_example\","
                                            + "\"externalAccountId\":\"ba_example_2\","
                                            + "\"holderName\":\"홍길동\",\"bankName\":\"다른은행\","
                                            + "\"bankCode\":\"088\",\"last4\":\"1234\","
                                            + "\"verificationStatus\":\"VERIFIED\",\"defaultAccount\":false}]"))),
            @ApiResponse(
                    responseCode = "401",
                    description = "로그인 필요 4103.",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "다른 회원 4300.",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class)))
    })
    public List<PayoutAccountResponseDto> list(@PathVariable UUID userId) {
        return payoutOnboardingService.list(userId);
    }

    @GetMapping("/{accountId}")
    @Operation(
            summary = "정산 계좌 요약 단건",
            description = "본인 요약만 반환한다. 없거나 삭제됐으면 404/4201. 다른 회원 요약이면 403/4300.")
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = PayoutAccountResponseDto.class),
                            examples = @ExampleObject(
                                    value = "{\"accountId\":\"33333333-3333-4333-8333-333333333333\","
                                            + "\"userId\":\"11111111-1111-4111-8111-111111111111\","
                                            + "\"stripeAccountId\":\"acct_example\","
                                            + "\"externalAccountId\":\"ba_example\","
                                            + "\"holderName\":\"홍길동\",\"bankName\":\"예시은행\","
                                            + "\"bankCode\":\"004\",\"last4\":\"6789\","
                                            + "\"verificationStatus\":\"VERIFIED\",\"defaultAccount\":true}"))),
            @ApiResponse(
                    responseCode = "403",
                    description = "다른 회원 4300.",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "요약 없음 4201.",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class)))
    })
    public PayoutAccountResponseDto getAccount(@PathVariable UUID userId, @PathVariable UUID accountId) {
        return payoutOnboardingService.getAccount(userId, accountId);
    }

    @PutMapping("/{accountId}/default")
    @Operation(
            summary = "기본 정산 계좌 지정",
            description = "VERIFIED 요약만 기본이 된다. 그 외는 409/4020. 회원당 기본은 하나다.")
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    content = @Content(schema = @Schema(implementation = PayoutAccountResponseDto.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "다른 회원 4300.",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "요약 없음 4201.",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class))),
            @ApiResponse(
                    responseCode = "409",
                    description = "VERIFIED가 아님 4020.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = @ExampleObject(
                                    value = "{\"timestamp\":\"2026-12-09 00:00:00.000\",\"status\":409,"
                                            + "\"code\":4020,"
                                            + "\"message\":\"인증된 정산 계좌만 기본으로 지정할 수 있습니다.\"}")))
    })
    public PayoutAccountResponseDto markDefault(@PathVariable UUID userId, @PathVariable UUID accountId) {
        return payoutOnboardingService.markDefault(userId, accountId);
    }

    @DeleteMapping("/{accountId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(
            summary = "정산 계좌 요약 삭제",
            description = "로그인한 본인만 호출한다. "
                    + "먼저 Stripe DELETE /v1/accounts/{acct}/external_accounts/{ba} 가 성공하거나 "
                    + "404로 이미 없는 계좌이면 member_payout_account 행을 소프트 삭제한다. "
                    + "타임아웃이거나 404가 아닌 4xx·5xx면 로컬 행은 유지하고 502/5020이다. "
                    + "전체 계좌번호는 읽지 않는다. 없거나 이미 삭제됐으면 404/4201. 다른 회원은 403/4300.")
    @ApiResponses({
            @ApiResponse(responseCode = "204", description = "소프트 삭제. 본문 없음."),
            @ApiResponse(
                    responseCode = "401",
                    description = "로그인 필요 4103.",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "다른 회원 4300.",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class))),
            @ApiResponse(
                    responseCode = "404",
                    description = "요약 없음 4201.",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class))),
            @ApiResponse(
                    responseCode = "502",
                    description = "404가 아닌 Stripe 삭제 실패 5020. 로컬 행은 유지한다.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = @ExampleObject(
                                    value = "{\"timestamp\":\"2026-12-09 00:00:00.000\",\"status\":502,"
                                            + "\"code\":5020,"
                                            + "\"message\":\"정산 계좌 온보딩을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.\"}")))
    })
    public void deleteAccount(@PathVariable UUID userId, @PathVariable UUID accountId) {
        payoutOnboardingService.deleteAccount(userId, accountId);
    }
}
