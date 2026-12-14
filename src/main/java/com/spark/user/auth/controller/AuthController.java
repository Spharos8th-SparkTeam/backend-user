package com.spark.user.auth.controller;

import com.spark.user.auth.LoginAccessToken;
import com.spark.user.auth.RefreshTokenHeader;
import com.spark.user.auth.TokenResponseHeaders;
import com.spark.user.auth.dto.request.AuthLoginRequestDto;
import com.spark.user.auth.dto.request.AuthPasswordResetRequestDto;
import com.spark.user.auth.dto.request.AuthPasswordUpdateRequestDto;
import com.spark.user.auth.dto.request.AuthSignupRequestDto;
import com.spark.user.auth.dto.request.AuthSocialLoginRequestDto;
import com.spark.user.auth.dto.request.AuthSocialSignupRequestDto;
import com.spark.user.auth.dto.response.SocialSignupRequiredResponseDto;
import com.spark.user.auth.service.AuthService;
import com.spark.user.auth.service.IssuedLogin;
import com.spark.user.common.config.SwaggerConfig;
import com.spark.user.common.error.ErrorResponseDto;
import com.spark.user.user.dto.response.UserResponseDto;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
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
            description = "확인 200의 verificationToken으로 이메일, SIGNUP 용도, 만료, 미사용, 증표 일치를 확인한 뒤 "
                    + "회원, 비밀번호 해시, 약관 동의와 증표 소비를 한 트랜잭션으로 저장한다. "
                    + "발송 201의 응답에는 증표가 없고, 증표가 없으면 저장하지 않는다. "
                    + "요청 이메일은 발송 때 저장한 주소와 같아야 하고, 회원 저장과 중복 검사는 그 주소를 쓴다. "
                    + "닉네임은 요청에 받지 않고 서버가 만들어 저장한 값을 응답한다. "
                    + "가입 비밀번호는 10~20자이며 숫자, 영문 대문자, 영문 소문자, 특수문자(! ~ - * ^) 중 "
                    + "3종류 이상이어야 하고, UTF-8 72바이트를 넘으면 해시하기 전에 거절한다. "
                    + "비밀번호와 증표 원문은 응답에 포함하지 않는다. "
                    + "가입 201은 계정 생성이다. 로그인 토큰은 여기서 주지 않고 별도 로그인 200에서 받는다. "
                    + "요청 예시의 agreements는 member-schema.sql 시드 필수 약관 SERVICE, PRIVACY, PAYMENT다. "
                    + "약관 데이터가 다른 환경에서는 GET /api/v1/terms 응답의 필수 termsId를 쓴다. "
                    + "필수 약관 검증은 그대로다.")
    public UserResponseDto signup(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = AuthSignupRequestDto.class),
                            examples = @ExampleObject(
                                    name = "3. 최종 가입",
                                    summary = "3. 최종 가입",
                                    description = "email, 테스트 비밀번호, preferredLanguage, 필수 약관 3건은 예시를 유지한다. "
                                            + "verificationToken만 확인 200에서 받은 값으로 바꾼다. "
                                            + "nickname은 넣지 않는다. "
                                            + "agreements는 member-schema.sql 시드의 SERVICE, PRIVACY, PAYMENT다. "
                                            + "약관 데이터가 다른 환경에서는 GET /api/v1/terms 응답에서 "
                                            + "required가 true인 termsId를 쓴다.",
                                    value = "{\"email\":\"user@example.com\","
                                            + "\"verificationToken\":\"example-verification-token\","
                                            + "\"password\":\"Password123!\","
                                            + "\"preferredLanguage\":\"ko\","
                                            + "\"agreements\":["
                                            + "{\"termsId\":\"a1000001-0000-4000-8000-000000000001\",\"agreed\":true},"
                                            + "{\"termsId\":\"a1000001-0000-4000-8000-000000000002\",\"agreed\":true},"
                                            + "{\"termsId\":\"a1000001-0000-4000-8000-000000000003\",\"agreed\":true}"
                                            + "]}")))
            @Valid @RequestBody AuthSignupRequestDto request) {
        return authService.signup(request);
    }

    @PostMapping("/login")
    @Operation(
            summary = "로그인",
            description = "이메일과 비밀번호 해시, 회원 상태를 확인한 뒤에만 HS256 JWT를 발급한다. "
                    + "sub는 회원 UUID다. 응답 본문에는 비밀번호와 토큰을 넣지 않는다. "
                    + "액세스 토큰은 Authorization 응답 헤더의 Bearer 값이다. "
                    + "같은 응답의 X-Refresh-Token 헤더가 현재 로그인 세션의 리프레시 토큰이다. "
                    + "Next.js 서버가 두 헤더를 읽어 HttpOnly 쿠키로 저장한다. 이 서비스는 쿠키를 쓰지 않는다. "
                    + "Cache-Control은 no-store다. "
                    + "Swagger Authorize에는 Authorization의 Bearer를 뺀 토큰 문자열만 넣는다. "
                    + "curl과 프론트는 Authorization 헤더에 Bearer를 한 번 붙인다. "
                    + "가입 201은 계정 생성이고, 토큰은 이 로그인 200에서 받는다. "
                    + "세션 절대 만료는 로그인 시점부터 14일이고 갱신해도 늘지 않는다. "
                    + "발급 설정이 없으면 성공 프로필을 반환하지 않는다.")
    @ApiResponse(
            responseCode = "200",
            description = "회원 프로필. 토큰은 Authorization과 X-Refresh-Token 헤더에만 있다.",
            headers = {
                    @Header(name = "Authorization", description = "Bearer 액세스 JWT"),
                    @Header(name = RefreshTokenHeader.NAME, description = "현재 세션의 리프레시 토큰. 본문에 넣지 않는다."),
                    @Header(name = "Cache-Control", description = "no-store")
            })
    public UserResponseDto login(
            @Valid @RequestBody AuthLoginRequestDto request,
            HttpServletResponse response) {
        TokenResponseHeaders.noStore(response);
        IssuedLogin issued = authService.login(request);
        deliver(issued, response);
        return issued.getProfile();
    }

    @PostMapping("/social/signup")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(
            summary = "소셜 회원 가입",
            description = "GOOGLE idToken의 서명, 발급자, audience, 만료를 검증하고 sub로 소셜 연결을 만든다. "
                    + "요청의 providerUserId와 nickname은 받지 않는다. 닉네임은 서버가 만들어 응답한다. "
                    + "idToken을 다시 검증하고 저장 이메일을 정한다. "
                    + "검증된 Gmail과 email_verified가 참이고 hd가 있는 Workspace는 인증번호 없이 그 주소를 저장한다. "
                    + "email_verified가 참이어도 Gmail이 아니고 hd가 없으면 자체 인증이 필요하다. "
                    + "이메일이 없거나 자체 확인이 필요하면 SOCIAL_SIGNUP 증표 주소를 저장한다. "
                    + "SIGNUP 증표와 비밀번호 변경, 탈퇴 증표는 쓸 수 없다. "
                    + "같은 이메일의 기존 회원은 연결하지 않는다. 비밀번호 행은 만들지 않는다. "
                    + "가입 201은 계정 생성이다. 액세스 토큰은 소셜 로그인 200에서 받는다. "
                    + "GOOGLE_CLIENT_ID가 없으면 성공으로 응답하지 않는다. "
                    + "인증서 조회 실패는 503/5030이고 잘못된 토큰 401/4107과 구분한다.")
    public UserResponseDto signupWithSocial(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = AuthSocialSignupRequestDto.class),
                            examples = @ExampleObject(
                                    name = "Google 가입",
                                    value = "{\"provider\":\"GOOGLE\","
                                            + "\"idToken\":\"example-google-id-token\","
                                            + "\"email\":\"user@example.com\","
                                            + "\"verificationToken\":\"example-verification-token\","
                                            + "\"preferredLanguage\":\"ko\","
                                            + "\"agreements\":["
                                            + "{\"termsId\":\"a1000001-0000-4000-8000-000000000001\",\"agreed\":true},"
                                            + "{\"termsId\":\"a1000001-0000-4000-8000-000000000002\",\"agreed\":true},"
                                            + "{\"termsId\":\"a1000001-0000-4000-8000-000000000003\",\"agreed\":true}"
                                            + "]}")))
            @Valid @RequestBody AuthSocialSignupRequestDto request) {
        return authService.signupWithSocial(request);
    }

    @PostMapping("/social/login")
    @Operation(
            summary = "소셜 로그인",
            description = "GOOGLE idToken을 검증한 sub로 연결을 찾는다. "
                    + "ACTIVE 회원이면 이메일 로그인과 같은 HS256 액세스 토큰을 Authorization Bearer로 반환한다. "
                    + "리프레시 토큰도 같은 X-Refresh-Token 헤더로 반환한다. Cache-Control은 no-store다. "
                    + "연결이 없으면 401/4106이고 토큰은 없다. "
                    + "본문의 email, emailInputRequired, emailVerificationRequired로 가입 화면을 가른다. "
                    + "잘못된 토큰은 401/4107, 인증서 조회 실패는 503/5030, 설정이 없으면 401/4108, "
                    + "정지는 401/4101, 탈퇴는 401/4102다. "
                    + "providerUserId는 인증 근거로 쓰지 않는다.")
    @ApiResponse(
            responseCode = "200",
            description = "연결된 ACTIVE 회원. Authorization과 X-Refresh-Token 헤더에 토큰이 있다.",
            headers = {
                    @Header(name = "Authorization", description = "Bearer 액세스 JWT"),
                    @Header(name = RefreshTokenHeader.NAME, description = "현재 세션의 리프레시 토큰. 본문에 넣지 않는다."),
                    @Header(name = "Cache-Control", description = "no-store")
            })
    @ApiResponse(
            responseCode = "401",
            description = "4106 신규 가입 필요, 4107 잘못된 Google 토큰, 4108 설정 없음, 4101 정지, 4102 탈퇴",
            content = {
                    @Content(schema = @Schema(implementation = SocialSignupRequiredResponseDto.class)),
                    @Content(schema = @Schema(implementation = ErrorResponseDto.class))
            })
    public UserResponseDto loginWithSocial(
            @Valid @RequestBody AuthSocialLoginRequestDto request,
            HttpServletResponse response) {
        TokenResponseHeaders.noStore(response);
        IssuedLogin issued = authService.loginWithSocial(request);
        deliver(issued, response);
        return issued.getProfile();
    }

    @PostMapping("/refresh")
    @Operation(
            summary = "액세스 토큰 갱신",
            description = "X-Refresh-Token으로 현재 로그인 세션을 확인한다. "
                    + "액세스 JWT가 없거나 만료돼도 이 POST는 호출할 수 있다. "
                    + "성공하면 새 액세스 JWT를 Authorization Bearer로, 새 리프레시 토큰을 X-Refresh-Token으로 돌려준다. "
                    + "이전 리프레시 토큰은 그 요청에서 소진된다. 소진된 토큰을 다시 쓰면 해당 세션을 폐기하고 401/4105다. "
                    + "세션 절대 만료가 지났으면 401/4104이고 만료 시각은 늘지 않는다. "
                    + "정지 401/4101, 탈퇴 401/4102는 로그인과 같다. "
                    + "응답 본문은 로그인과 같은 회원 프로필이고 토큰은 본문에 넣지 않는다. "
                    + "Cache-Control은 no-store다. 다른 기기의 세션은 유지한다.")
    @ApiResponse(
            responseCode = "200",
            description = "회전된 토큰. 본문은 회원 프로필이다.",
            headers = {
                    @Header(name = "Authorization", description = "Bearer 액세스 JWT"),
                    @Header(name = RefreshTokenHeader.NAME, description = "새로 발급한 리프레시 토큰. 이전 값은 더 이상 쓸 수 없다."),
                    @Header(name = "Cache-Control", description = "no-store")
            })
    public UserResponseDto refresh(
            @Parameter(
                    name = RefreshTokenHeader.NAME,
                    in = ParameterIn.HEADER,
                    description = "로그인 또는 직전 갱신 응답의 리프레시 토큰. 없으면 401/4105다.")
            @RequestHeader(value = RefreshTokenHeader.NAME, required = false) String refreshToken,
            HttpServletResponse response) {
        TokenResponseHeaders.noStore(response);
        IssuedLogin issued = authService.refresh(refreshToken);
        deliver(issued, response);
        return issued.getProfile();
    }

    @PostMapping("/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(
            summary = "로그아웃",
            description = "X-Refresh-Token이 가리키는 현재 로그인 세션만 폐기한다. "
                    + "다른 기기의 세션은 유지한다. 같은 요청을 다시 보내거나 토큰이 없어도 204다. "
                    + "이미 발급된 액세스 JWT는 만료 시각까지 서명상 유효하다. 폐기 목록은 두지 않는다. "
                    + "쿠키를 지우기 전에 이 API를 호출한다.")
    public void logout(
            @Parameter(
                    name = RefreshTokenHeader.NAME,
                    in = ParameterIn.HEADER,
                    description = "폐기할 현재 세션의 리프레시 토큰. 없거나 이미 폐기된 값도 204다.")
            @RequestHeader(value = RefreshTokenHeader.NAME, required = false) String refreshToken) {
        authService.logout(refreshToken);
    }

    @PostMapping("/password/reset")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(
            summary = "비밀번호 재설정",
            description = "로그인하지 않는다. Authorization을 넣지 않는다. "
                    + "PASSWORD_RESET 확인 200의 verificationToken으로 "
                    + "이메일, 용도, 만료, 미사용, 증표 일치를 확인한 뒤 비밀번호 해시를 바꾸고 증표를 한 번 소비한다. "
                    + "새 비밀번호 JSON 필드 이름은 password다. "
                    + "SIGNUP 등 다른 용도 증표와 이메일 불일치는 400/4004이고 저장하지 않는다. "
                    + "없는 계정, 정지, 탈퇴는 같은 401/4100이다. "
                    + "소셜 전용 회원(member_credential 없음)은 비밀번호 재설정 대상이 아니며 401/4100이다. "
                    + "새 비밀번호는 가입과 같이 10~20자이며 숫자, 영문 대문자, 영문 소문자, "
                    + "특수문자(! ~ - * ^) 중 3종류 이상이어야 한다. "
                    + "규칙에 맞지 않거나 UTF-8 72바이트를 넘으면 해시하기 전에 거절하고 증표는 남는다. "
                    + "성공하면 그 회원의 리프레시 세션을 모두 폐기한다. 실패한 재설정은 세션을 유지한다. "
                    + "이미 발급된 액세스 JWT는 만료까지 유효하다.")
    public void resetPassword(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = AuthPasswordResetRequestDto.class),
                            examples = @ExampleObject(
                                    name = "비밀번호 재설정",
                                    summary = "로그인 없이 재설정",
                                    description = "Bearer를 넣지 않는다. "
                                            + "verificationToken은 PASSWORD_RESET 확인 200의 값이다. "
                                            + "새 비밀번호 필드 이름은 password다.",
                                    value = "{\"email\":\"user@example.com\","
                                            + "\"verificationToken\":\"example-verification-token\","
                                            + "\"password\":\"NewPassword123!\"}")))
            @Valid @RequestBody AuthPasswordResetRequestDto request) {
        authService.resetPassword(request);
    }

    @PatchMapping("/password")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @SecurityRequirement(name = SwaggerConfig.BEARER_AUTH)
    @Operation(
            summary = "비밀번호 변경",
            description = "Bearer 액세스 토큰, 현재 비밀번호, PASSWORD_CHANGE 확인 200의 verificationToken이 모두 필요하다. "
                    + "증표 이메일은 로그인 회원 이메일과 같아야 한다. 성공하면 해시를 바꾸고 증표를 한 번 소비한다. "
                    + "새 비밀번호 JSON 필드 이름은 password다. currentPassword는 현재 비밀번호다. "
                    + "SIGNUP 등 다른 용도 증표와 이메일 불일치는 400/4004이고 저장하지 않는다. "
                    + "현재 비밀번호가 틀리면 401/4100이고 증표와 해시를 유지한다. "
                    + "새 비밀번호 규칙 불일치도 증표를 소비하지 않는다. "
                    + "정지 401/4101, 탈퇴 401/4102는 로그인과 같다. "
                    + "새 비밀번호는 가입·재설정과 같은 10~20자 규칙을 적용한다. "
                    + "현재 비밀번호는 저장 해시만 확인한다. "
                    + "소셜 전용 회원(member_credential 없음)은 비밀번호 변경 대상이 아니며 401/4100이다. "
                    + "성공하면 그 회원의 리프레시 세션을 모두 폐기한다. 실패한 변경은 세션을 유지한다. "
                    + "이미 발급된 액세스 JWT는 만료까지 유효하다.")
    public void updatePassword(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = AuthPasswordUpdateRequestDto.class),
                            examples = @ExampleObject(
                                    name = "비밀번호 변경",
                                    summary = "로그인 후 변경",
                                    description = "Swagger Authorize에 로그인 200 토큰을 넣는다. "
                                            + "verificationToken은 PASSWORD_CHANGE 확인 200의 값이다. "
                                            + "currentPassword는 현재 비밀번호, password는 새 비밀번호다.",
                                    value = "{\"currentPassword\":\"OldPassword123!\","
                                            + "\"verificationToken\":\"example-verification-token\","
                                            + "\"password\":\"NewPassword123!\"}")))
            @Valid @RequestBody AuthPasswordUpdateRequestDto request) {
        authService.updatePassword(request);
    }

    private void deliver(IssuedLogin issued, HttpServletResponse response) {
        LoginAccessToken accessToken = loginAccessToken.getIfAvailable();
        if (accessToken == null) {
            throw new IllegalStateException("로그인 토큰 발급이 연결되지 않았습니다.");
        }
        accessToken.deliver(issued.getAccessToken(), response);
        if (issued.getRefreshToken() == null || issued.getRefreshToken().isBlank()) {
            throw new IllegalStateException("로그인 토큰 발급이 연결되지 않았습니다.");
        }
        response.setHeader(RefreshTokenHeader.NAME, issued.getRefreshToken());
    }
}
