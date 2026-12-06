package com.spark.user.user.controller;

import com.spark.user.common.config.SwaggerConfig;
import com.spark.user.user.dto.request.UserUpdateRequestDto;
import com.spark.user.user.dto.request.UserWithdrawRequestDto;
import com.spark.user.user.dto.response.UserResponseDto;
import com.spark.user.user.service.UserService;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
@Tag(name = "회원", description = "회원 프로필")
@SecurityRequirement(name = SwaggerConfig.BEARER_AUTH)
public class UserController {

    private final UserService userService;

    @GetMapping("/{userId}")
    @Operation(
            summary = "회원 조회",
            description = "로그인 200의 userId와 Authorization을 쓴다. "
                    + "토큰의 회원 UUID와 경로 userId가 같을 때만 저장된 프로필을 반환한다. "
                    + "토큰이 없으면 401이고, 다른 회원이면 403이다.")
    public UserResponseDto getUser(@PathVariable UUID userId) {
        return userService.getUser(userId);
    }

    @PatchMapping("/{userId}")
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
    @Operation(
            summary = "회원 탈퇴",
            description = "로그인한 본인만 탈퇴한다. WITHDRAW 확인 200의 verificationToken과 현재 비밀번호를 둘 다 확인한 뒤 "
                    + "status를 WITHDRAWN으로 저장하고 withdrawnAt을 채운다. 성공한 증표는 한 번만 쓴다. "
                    + "틀린 현재 비밀번호는 증표를 소비하지 않는다. "
                    + "탈퇴 뒤 재로그인과 기존 토큰의 보호 API는 401이다. "
                    + "거래·결제·채팅 데이터 삭제와 보관 범위는 합의 전이라 회원 행과 다른 서비스 데이터는 지우지 않는다.")
    public void deleteUser(
            @PathVariable UUID userId,
            @Valid @RequestBody(required = false) UserWithdrawRequestDto request) {
        userService.deleteUser(userId, request);
    }
}
