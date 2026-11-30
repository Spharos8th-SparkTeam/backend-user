package com.spark.user.auth.controller;

import com.spark.user.auth.LoginAccessToken;
import com.spark.user.auth.dto.request.AuthLoginRequestDto;
import com.spark.user.auth.dto.request.AuthPasswordResetRequestDto;
import com.spark.user.auth.dto.request.AuthPasswordUpdateRequestDto;
import com.spark.user.auth.dto.request.AuthSignupRequestDto;
import com.spark.user.auth.dto.request.AuthSocialLoginRequestDto;
import com.spark.user.auth.dto.request.AuthSocialSignupRequestDto;
import com.spark.user.auth.service.AuthService;
import com.spark.user.auth.service.IssuedLogin;
import com.spark.user.user.dto.response.UserResponseDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
@Tag(name = "인증", description = "회원 가입과 로그인")
public class AuthController {

    private final AuthService authService;
    private final ObjectProvider<LoginAccessToken> loginAccessToken;

    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(
            summary = "회원 가입",
            description = "verificationToken으로 이메일, SIGNUP 용도, 만료, 미사용, 증표 일치를 확인한 뒤 "
                    + "회원, 비밀번호 해시, 약관 동의와 증표 소비를 한 트랜잭션으로 저장한다. "
                    + "증표가 없으면 저장하지 않는다. UTF-8 72바이트를 넘는 비밀번호는 해시하기 전에 거절한다. "
                    + "비밀번호와 증표 원문은 응답에 포함하지 않는다.")
    public UserResponseDto signup(@Valid @RequestBody AuthSignupRequestDto request) {
        return authService.signup(request);
    }

    @PostMapping("/login")
    @Operation(
            summary = "로그인",
            description = "이메일과 비밀번호 해시, 회원 상태를 확인한 뒤에만 RS256 JWT를 발급한다. "
                    + "sub는 회원 UUID다. 응답 본문에는 비밀번호와 토큰을 넣지 않는다. "
                    + "액세스 토큰은 Authorization 응답 헤더의 Bearer 값이다. "
                    + "발급 설정이 없으면 성공 프로필을 반환하지 않는다.")
    public UserResponseDto login(
            @Valid @RequestBody AuthLoginRequestDto request,
            HttpServletResponse response) {
        IssuedLogin issued = authService.login(request);
        LoginAccessToken accessToken = loginAccessToken.getIfAvailable();
        if (accessToken == null) {
            throw new IllegalStateException("로그인 토큰 발급이 연결되지 않았습니다.");
        }
        accessToken.deliver(issued.getAccessToken(), response);
        return issued.getProfile();
    }

    @PostMapping("/social/signup")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "소셜 회원 가입", description = "데이터는 저장하지 않는다. 공급자 증표가 생기기 전에는 로그인 없이 열지 않는다.")
    public UserResponseDto signupWithSocial(@Valid @RequestBody AuthSocialSignupRequestDto request) {
        return authService.signupWithSocial(request);
    }

    @PostMapping("/social/login")
    @Operation(
            summary = "소셜 로그인",
            description = "공급자 증표가 생기기 전에는 로그인 없이 열지 않는다. JWT는 응답에 포함하지 않는다.")
    public UserResponseDto loginWithSocial(@Valid @RequestBody AuthSocialLoginRequestDto request) {
        return authService.loginWithSocial(request);
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "로그아웃", description = "세션은 종료하지 않는다.")
    public void logout() {
        authService.logout();
    }

    @PostMapping("/password/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(
            summary = "비밀번호 재설정",
            description = "비밀번호는 변경하지 않는다. 재설정 증표가 생기기 전에는 로그인 없이 열지 않는다.")
    public void resetPassword(@Valid @RequestBody AuthPasswordResetRequestDto request) {
        authService.resetPassword(request);
    }

    @PatchMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "비밀번호 변경", description = "비밀번호는 변경하지 않는다. 로그인이 필요하다.")
    public void updatePassword(@Valid @RequestBody AuthPasswordUpdateRequestDto request) {
        authService.updatePassword(request);
    }
}
