package com.spark.user.account.controller;

import com.spark.user.account.dto.request.AccountCreateRequestDto;
import com.spark.user.account.service.AccountService;
import com.spark.user.common.config.SwaggerConfig;
import com.spark.user.common.error.ErrorResponseDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/users/{userId}/account")
@Tag(
        name = "사용하지 않는 계좌",
        description = "사용하지 말 것. 연동은 payout-account 온보딩과 payout-accounts만 쓴다. "
                + "이 경로는 요약 저장과 Stripe 호출이 없고 본인 호출은 410/4018이다.")
@SecurityRequirement(name = SwaggerConfig.BEARER_AUTH)
public class AccountController {

    private static final String RETIRED_EXAMPLE = "{\"timestamp\":\"2026-12-09 00:00:00.000\",\"status\":410,"
            + "\"code\":4018,"
            + "\"message\":\"이 경로는 사용하지 않습니다. 정산 계좌는 payout-account 온보딩과 payout-accounts를 사용하세요.\"}";

    private final AccountService accountService;

    public AccountController(AccountService accountService) {
        this.accountService = accountService;
    }

    @Deprecated
    @GetMapping
    @ResponseStatus(HttpStatus.GONE)
    @Operation(
            summary = "사용하지 말 것. payout-accounts를 사용",
            deprecated = true,
            description = "목록을 반환하지 않는다. 요약 테이블을 읽거나 쓰지 않고 Stripe를 호출하지 않는다. "
                    + "본인 호출은 410/4018이다. 계좌 목록은 GET /api/v1/users/{userId}/payout-accounts다.")
    @ApiResponses({
            @ApiResponse(
                    responseCode = "410",
                    description = "사용하지 않는 경로 4018. 계좌가 생긴 응답이 아니다.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = @ExampleObject(name = "사용하지 말 것", value = RETIRED_EXAMPLE))),
            @ApiResponse(
                    responseCode = "401",
                    description = "로그인 필요 4103.",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "다른 회원 4300.",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class)))
    })
    public void getAccounts(@PathVariable UUID userId) {
        accountService.rejectLegacyAccountList(userId);
    }

    @Deprecated
    @PostMapping
    @ResponseStatus(HttpStatus.GONE)
    @Operation(
            summary = "사용하지 말 것. payout-account 온보딩을 사용",
            deprecated = true,
            description = "AccountCreateRequestDto를 받아도 저장하지 않고 Stripe를 호출하지 않는다. "
                    + "201과 accountId를 주지 않는다. 본인 호출은 410/4018이다. "
                    + "등록은 POST /api/v1/users/{userId}/payout-account/onboarding-link다.")
    @ApiResponses({
            @ApiResponse(
                    responseCode = "410",
                    description = "사용하지 않는 경로 4018. 계좌 생성 성공이 아니다.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = @ExampleObject(name = "사용하지 말 것", value = RETIRED_EXAMPLE))),
            @ApiResponse(
                    responseCode = "401",
                    description = "로그인 필요 4103.",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class))),
            @ApiResponse(
                    responseCode = "403",
                    description = "다른 회원 4300.",
                    content = @Content(schema = @Schema(implementation = ErrorResponseDto.class)))
    })
    public void createAccount(
            @PathVariable UUID userId,
            @RequestBody AccountCreateRequestDto request) {
        accountService.rejectLegacyAccountCreate(userId, request);
    }
}
