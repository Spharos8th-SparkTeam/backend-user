package com.spark.user.payout.controller;

import com.spark.user.common.config.SwaggerConfig;
import com.spark.user.common.error.ErrorResponseDto;
import com.spark.user.payout.dto.request.PayoutOnboardingLinkRequestDto;
import com.spark.user.payout.dto.response.PayoutAccountResponseDto;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/users/{userId}/payout-account")
@RequiredArgsConstructor
@Tag(
        name = "정산 계좌 온보딩",
        description = "연동 순서: ONBOARD 링크의 url로 이동하고, 복귀 후 sync, 그다음 payout-accounts 목록. "
                + "구매·정산에 넘길 accountId는 sync가 성공할 때만 생긴다. "
                + "완료 후 ONBOARD는 409/4019다. 은행을 하나 더 붙일 때는 payout-accounts에 btok_를 POST한다. "
                + "UPDATE는 계좌 교체용이며 두 번째 은행을 추가하지 않는다. /account는 쓰지 않는다.")
@SecurityRequirement(name = SwaggerConfig.BEARER_AUTH)
public class PayoutOnboardingController {

    private final PayoutOnboardingService payoutOnboardingService;

    @PostMapping("/onboarding-link")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(
            summary = "정산 계좌 온보딩 링크 발급",
            description = "프론트 순서는 이 응답 url로 이동하고, 복귀 후 sync, 그다음 GET payout-accounts다. "
                    + "로그인한 본인만 호출한다. Gateway가 X-Internal-Token을 붙이면 그 sub와 경로 userId가 같아야 한다. "
                    + "예금주와 계좌번호를 받는 본문은 없다. purpose는 ONBOARD 또는 UPDATE다. "
                    + "ONBOARD이고 member_stripe_account가 없으면 대시보드 없는 연결 계정을 만든 뒤 account_onboarding 링크를 준다. "
                    + "이미 지급 가능한 계정에 ONBOARD를 내면 409/4019이며 account_onboarding을 다시 발급하지 않는다. "
                    + "UPDATE는 계좌 교체용이다. 지급 가능한 계정에만 주고 account_update 창을 연다. "
                    + "그 창은 기존 은행을 바꾸며 두 번째 은행을 추가하지 않는다. "
                    + "추가 은행은 POST payout-accounts의 btok_다. "
                    + "링크 발급과 복귀 URL만으로는 계좌 행을 만들지 않는다. "
                    + "구매·정산에 넘길 accountId는 복귀 후 sync가 성공할 때만 생긴다. "
                    + "회원 원장이 없으면 404/4200이다. Stripe 실패는 502/5020이다. "
                    + "Authorize에는 로그인 200의 Bearer만 넣는다.")
    @ApiResponses({
            @ApiResponse(
                    responseCode = "201",
                    description = "이동할 URL. acct_와 계좌번호는 없다.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = PayoutOnboardingLinkResponseDto.class),
                            examples = {
                                    @ExampleObject(
                                            name = "ONBOARD",
                                            summary = "처음 또는 미완료",
                                            description = "url로 이동한다. 복귀 후 sync를 호출한다.",
                                            value = "{\"url\":\"https://connect.stripe.com/setup/s/example\","
                                                    + "\"expiresAt\":\"2030-01-01T00:05:00Z\","
                                                    + "\"purpose\":\"ONBOARD\",\"linkType\":\"account_onboarding\"}"),
                                    @ExampleObject(
                                            name = "UPDATE",
                                            summary = "계좌 교체",
                                            description = "계좌 교체용 account_update 창이다. 기존 은행을 바꾸며 두 번째 은행을 추가하지 않는다.",
                                            value = "{\"url\":\"https://connect.stripe.com/setup/s/example\","
                                                    + "\"expiresAt\":\"2030-01-01T00:05:00Z\","
                                                    + "\"purpose\":\"UPDATE\",\"linkType\":\"account_update\"}")
                            })),
            @ApiResponse(
                    responseCode = "400",
                    description = "purpose가 ONBOARD 또는 UPDATE가 아님 4000.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = @ExampleObject(
                                    name = "용도 오류",
                                    value = "{\"timestamp\":\"2026-12-09 00:00:00.000\",\"status\":400,"
                                            + "\"code\":4000,\"message\":\"입력값이 올바르지 않습니다.\"}"))),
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
                    description = "회원 원장 없음 4200.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = @ExampleObject(
                                    name = "회원 없음",
                                    value = "{\"timestamp\":\"2026-12-09 00:00:00.000\",\"status\":404,"
                                            + "\"code\":4200,\"message\":\"회원 정보를 찾을 수 없습니다.\"}"))),
            @ApiResponse(
                    responseCode = "409",
                    description = "완료 계정의 ONBOARD, 또는 미완료·매핑 없음의 UPDATE. 4019.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = @ExampleObject(
                                    name = "용도 불일치",
                                    value = "{\"timestamp\":\"2026-12-09 00:00:00.000\",\"status\":409,"
                                            + "\"code\":4019,"
                                            + "\"message\":\"정산 계좌 링크 용도가 계정 상태와 맞지 않습니다.\"}"))),
            @ApiResponse(
                    responseCode = "502",
                    description = "Stripe 호출 실패 또는 설정 없음 5020. VERIFIED로 두지 않는다.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = @ExampleObject(
                                    name = "발급 실패",
                                    value = "{\"timestamp\":\"2026-12-09 00:00:00.000\",\"status\":502,"
                                            + "\"code\":5020,"
                                            + "\"message\":\"정산 계좌 온보딩을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.\"}")))
    })
    public PayoutOnboardingLinkResponseDto createOnboardingLink(
            @PathVariable UUID userId,
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = PayoutOnboardingLinkRequestDto.class),
                            examples = {
                                    @ExampleObject(
                                            name = "ONBOARD",
                                            summary = "첫 신원 인증",
                                            value = "{\"purpose\":\"ONBOARD\"}"),
                                    @ExampleObject(
                                            name = "UPDATE",
                                            summary = "계좌 교체",
                                            description = "완료 계정의 기존 은행을 바꾸는 링크다. 은행을 하나 더 붙이지 않는다.",
                                            value = "{\"purpose\":\"UPDATE\"}")
                            }))
            @RequestBody PayoutOnboardingLinkRequestDto request) {
        return payoutOnboardingService.createOnboardingLink(userId, request);
    }

    @PostMapping("/sync")
    @Operation(
            summary = "정산 계좌 요약 동기화",
            description = "url 이동 뒤 복귀하면 이 API를 호출한다. 화면 도착만으로는 저장하지 않는다. "
                    + "구매·정산에 넘길 accountId는 이 호출이 성공할 때만 생긴다. "
                    + "은행 목록은 GET /v1/accounts/{acct}/external_accounts 이고 object=bank_account 다. "
                    + "status가 new, verified, validated이고 수취 capability가 active이며 "
                    + "requirements의 현재 제출분이 없을 때만 VERIFIED다. "
                    + "verification_failed 또는 errored면 FAILED다. "
                    + "tokenized_account_number_deactivated와 그 외 미완료는 PENDING이다. "
                    + "FAILED와 PENDING은 기본이 아니다. "
                    + "기본 계좌는 VERIFIED 중 default_for_currency가 참인 계좌다. 없으면 첫 VERIFIED다. PENDING은 기본이 아니다. "
                    + "목록 호출이 실패하거나 항목은 있는데 ba_가 없으면 행을 지우지 않고 502/5020이다. "
                    + "목록이 비어 있으면 같은 Stripe 계정의 활성 행을 소프트 삭제하고 삭제되지 않은 목록을 반환한다. "
                    + "목록에 없는 기존 ba_는 소프트 삭제한다. "
                    + "같은 ba_는 한 행이다. 매핑이 없으면 404/4201이며 Stripe를 호출하지 않는다. "
                    + "응답은 해당 회원의 삭제되지 않은 요약 목록이다.")
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "저장된 요약. 미완료는 VERIFIED가 아니다.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = PayoutAccountResponseDto.class),
                            examples = {
                                    @ExampleObject(
                                            name = "VERIFIED",
                                            summary = "지급 가능한 계좌",
                                            value = "[{\"accountId\":\"33333333-3333-4333-8333-333333333333\","
                                                    + "\"userId\":\"11111111-1111-4111-8111-111111111111\","
                                                    + "\"stripeAccountId\":\"acct_example\","
                                                    + "\"externalAccountId\":\"ba_example\","
                                                    + "\"holderName\":\"홍길동\",\"bankName\":\"예시은행\","
                                                    + "\"bankCode\":\"004\",\"last4\":\"6789\","
                                                    + "\"verificationStatus\":\"VERIFIED\",\"defaultAccount\":true}]"),
                                    @ExampleObject(
                                            name = "PENDING",
                                            summary = "은행 계좌는 있으나 온보딩 미완료",
                                            description = "복귀했어도 VERIFIED로 저장하지 않는다.",
                                            value = "[{\"accountId\":\"33333333-3333-4333-8333-333333333333\","
                                                    + "\"userId\":\"11111111-1111-4111-8111-111111111111\","
                                                    + "\"stripeAccountId\":\"acct_example\","
                                                    + "\"externalAccountId\":\"ba_example\","
                                                    + "\"holderName\":\"홍길동\",\"bankName\":\"예시은행\","
                                                    + "\"bankCode\":\"004\",\"last4\":\"6789\","
                                                    + "\"verificationStatus\":\"PENDING\",\"defaultAccount\":false}]")
                            })),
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
                    description = "회원 없음 4200. 매핑 없음 4201.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = @ExampleObject(
                                    name = "매핑 없음",
                                    value = "{\"timestamp\":\"2026-12-09 00:00:00.000\",\"status\":404,"
                                            + "\"code\":4201,\"message\":\"정산 계좌가 등록되어 있지 않습니다.\"}"))),
            @ApiResponse(
                    responseCode = "502",
                    description = "조회 실패 5020. VERIFIED로 두지 않는다.",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class)))
    })
    public List<PayoutAccountResponseDto> sync(@PathVariable UUID userId) {
        return payoutOnboardingService.sync(userId);
    }

    @GetMapping("/status")
    @Operation(
            summary = "정산 계좌 온보딩 상태 조회",
            description = "계좌 선택은 이 응답이 아니라 sync 다음의 payout-accounts다. "
                    + "매핑이 없으면 200 UNREGISTERED이고 Stripe를 호출하지 않는다. "
                    + "INCOMPLETE와 COMPLETE는 Stripe 조회 결과만 반영한다. "
                    + "이 API는 요약 행을 쓰지 않는다. 복귀만으로 COMPLETE나 VERIFIED가 되지 않는다. "
                    + "응답에 acct_를 넣지 않는다.")
    @ApiResponses({
            @ApiResponse(
                    responseCode = "200",
                    description = "매핑 없음은 UNREGISTERED. 있으면 Stripe 조회 결과.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = PayoutAccountStatusResponseDto.class),
                            examples = {
                                    @ExampleObject(
                                            name = "UNREGISTERED",
                                            value = "{\"userId\":\"11111111-1111-4111-8111-111111111111\","
                                                    + "\"registrationStatus\":\"UNREGISTERED\"}"),
                                    @ExampleObject(
                                            name = "INCOMPLETE",
                                            value = "{\"userId\":\"11111111-1111-4111-8111-111111111111\","
                                                    + "\"registrationStatus\":\"INCOMPLETE\"}"),
                                    @ExampleObject(
                                            name = "COMPLETE",
                                            description = "수취 capability가 active이고 requirements의 현재 제출분이 없을 때다.",
                                            value = "{\"userId\":\"11111111-1111-4111-8111-111111111111\","
                                                    + "\"registrationStatus\":\"COMPLETE\"}")
                            })),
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
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class))),
            @ApiResponse(
                    responseCode = "502",
                    description = "조회 실패 5020. 완료로 두지 않는다.",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class)))
    })
    public PayoutAccountStatusResponseDto getStatus(@PathVariable UUID userId) {
        return payoutOnboardingService.getStatus(userId);
    }
}
