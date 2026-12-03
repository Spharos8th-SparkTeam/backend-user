package com.spark.user.account.controller;

import com.spark.user.account.dto.request.AccountCreateRequestDto;
import com.spark.user.account.dto.request.AccountUpdateRequestDto;
import com.spark.user.account.dto.response.AccountResponseDto;
import com.spark.user.account.service.AccountService;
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
@RequestMapping("/api/v1/users/{userId}/account")
@RequiredArgsConstructor
@Tag(name = "정산 계좌", description = "회원 정산 계좌")
@SecurityRequirement(name = SwaggerConfig.BEARER_AUTH)
public class AccountController {

    private final AccountService accountService;

    @GetMapping
    @Operation(
            summary = "정산 계좌 목록 조회",
            description = "로그인한 회원의 삭제되지 않은 정산 계좌 배열을 반환한다. 없으면 빈 배열이다. "
                    + "계좌번호, 암호문, 암호화 키는 포함하지 않는다.")
    public List<AccountResponseDto> getAccounts(@PathVariable UUID userId) {
        return accountService.getAccounts(userId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(
            summary = "정산 계좌 등록",
            description = "로그인한 회원의 정산 계좌를 저장한다. 계좌번호는 암호문만 저장하고 응답에는 포함하지 않는다. "
                    + "기본 계좌는 회원당 최대 하나다.")
    public AccountResponseDto createAccount(
            @PathVariable UUID userId,
            @Valid @RequestBody AccountCreateRequestDto request) {
        return accountService.createAccount(userId, request);
    }

    @PatchMapping("/{accountId}")
    @Operation(
            summary = "정산 계좌 수정",
            description = "로그인한 회원의 정산 계좌만 수정한다. 요청에 없는 필드는 유지한다. "
                    + "계좌번호는 바꿀 때만 받고 응답에는 포함하지 않는다. "
                    + "기본 계좌로 지정하면 기존 기본 계좌는 해제한다. 응답은 수정된 계좌다.")
    public AccountResponseDto updateAccount(
            @PathVariable UUID userId,
            @PathVariable UUID accountId,
            @Valid @RequestBody AccountUpdateRequestDto request) {
        return accountService.updateAccount(userId, accountId, request);
    }

    @DeleteMapping("/{accountId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(
            summary = "정산 계좌 삭제",
            description = "로그인한 회원의 정산 계좌를 삭제한다. deleted_at을 채우고 목록에서 제외한다. "
                    + "성공 본문은 없다. 기본 계좌도 삭제하며 다른 계좌를 기본으로 올리지 않는다.")
    public void deleteAccount(@PathVariable UUID userId, @PathVariable UUID accountId) {
        accountService.deleteAccount(userId, accountId);
    }
}
