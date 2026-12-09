package com.spark.user.email.controller;

import com.spark.user.common.error.ErrorResponseDto;
import com.spark.user.email.dto.request.EmailVerificationRequestDto;
import com.spark.user.email.dto.response.EmailVerificationResponseDto;
import com.spark.user.email.service.EmailVerificationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.ExampleObject;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/email")
@RequiredArgsConstructor
@Tag(name = "이메일 인증", description = "인증번호 발송과 확인")
public class EmailVerificationController {

    private final EmailVerificationService emailVerificationService;

    @PostMapping("/verifications")
    @Operation(
            summary = "이메일 인증 발송/확인",
            description = "SIGNUP, SOCIAL_SIGNUP, PASSWORD_RESET, PASSWORD_CHANGE, WITHDRAW를 처리한다. "
                    + "verificationCode는 확인 요청에만 넣는다. 필드가 없으면 발송(201), 값이 있으면 확인(200)이다. "
                    + "빈 문자열과 공백은 확인으로 보고 6자리가 아니면 400이다. "
                    + "확인 200만 용도별 일회용 verificationToken을 반환한다. 발송 201에는 없다. "
                    + "SIGNUP과 SOCIAL_SIGNUP 증표는 서로 바꿔 쓸 수 없다. "
                    + "확인은 발송 때 저장한 주소와 같은 요청만 받는다. "
                    + "이메일과 용도마다 재발송 간격, 시간당 발송 한도, 인증번호 실패 횟수를 넘기면 429이다. "
                    + "인증번호와 증표 원문은 DB와 로그에 남기지 않는다. "
                    + "MAIL_HOST가 있으면 SMTP로 보내고, 없으면 발송은 저장하지 않고 실패한다.")
    @ApiResponses({
            @ApiResponse(
                    responseCode = "201",
                    description = "인증번호 발송. verificationToken은 없다.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = EmailVerificationResponseDto.class),
                            examples = {
                                    @ExampleObject(
                                            name = "SIGNUP 발송",
                                            value = "{\"email\":\"user@example.com\",\"purpose\":\"SIGNUP\","
                                                    + "\"expiresAt\":\"2026-11-29T20:10:00\"}"),
                                    @ExampleObject(
                                            name = "PASSWORD_RESET 발송",
                                            description = "verificationToken은 없다.",
                                            value = "{\"email\":\"user@example.com\",\"purpose\":\"PASSWORD_RESET\","
                                                    + "\"expiresAt\":\"2026-11-29T20:10:00\"}"),
                                    @ExampleObject(
                                            name = "PASSWORD_CHANGE 발송",
                                            description = "verificationToken은 없다.",
                                            value = "{\"email\":\"user@example.com\",\"purpose\":\"PASSWORD_CHANGE\","
                                                    + "\"expiresAt\":\"2026-11-29T20:10:00\"}"),
                                    @ExampleObject(
                                            name = "WITHDRAW 발송",
                                            description = "verificationToken은 없다. 이 다음 확인 200의 증표를 탈퇴 DELETE에 넣는다.",
                                            value = "{\"email\":\"user@example.com\",\"purpose\":\"WITHDRAW\","
                                                    + "\"expiresAt\":\"2026-11-29T20:10:00\"}")
                            })),
            @ApiResponse(
                    responseCode = "200",
                    description = "인증번호 확인. verificationToken이 있다. verificationCode는 응답에 없다.",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = EmailVerificationResponseDto.class),
                            examples = {
                                    @ExampleObject(
                                            name = "SIGNUP 확인",
                                            value = "{\"email\":\"user@example.com\",\"purpose\":\"SIGNUP\","
                                                    + "\"expiresAt\":\"2026-11-29T20:10:00\","
                                                    + "\"verificationToken\":\"example-verification-token\"}"),
                                    @ExampleObject(
                                            name = "PASSWORD_RESET 확인",
                                            description = "이 verificationToken만 재설정 POST에 넣는다.",
                                            value = "{\"email\":\"user@example.com\",\"purpose\":\"PASSWORD_RESET\","
                                                    + "\"expiresAt\":\"2026-11-29T20:10:00\","
                                                    + "\"verificationToken\":\"example-verification-token\"}"),
                                    @ExampleObject(
                                            name = "PASSWORD_CHANGE 확인",
                                            description = "이 verificationToken만 변경 PATCH에 넣는다.",
                                            value = "{\"email\":\"user@example.com\",\"purpose\":\"PASSWORD_CHANGE\","
                                                    + "\"expiresAt\":\"2026-11-29T20:10:00\","
                                                    + "\"verificationToken\":\"example-verification-token\"}"),
                                    @ExampleObject(
                                            name = "WITHDRAW 확인",
                                            description = "이 verificationToken과 현재 비밀번호를 탈퇴 DELETE에 넣는다. 성공은 204다.",
                                            value = "{\"email\":\"user@example.com\",\"purpose\":\"WITHDRAW\","
                                                    + "\"expiresAt\":\"2026-11-29T20:10:00\","
                                                    + "\"verificationToken\":\"example-verification-token\"}")
                            })),
            @ApiResponse(
                    responseCode = "429",
                    description = "이메일·용도별 발송 간격, 시간당 발송 한도, 인증 시도 제한",
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = ErrorResponseDto.class),
                            examples = @ExampleObject(
                                    name = "시도 제한",
                                    value = "{\"timestamp\":\"2026-11-29 20:01:00.000\",\"status\":429,"
                                            + "\"code\":9002,\"message\":\"이메일 인증 시도 횟수를 초과했습니다.\"}")))
    })
    public ResponseEntity<EmailVerificationResponseDto> createEmailVerification(
            @io.swagger.v3.oas.annotations.parameters.RequestBody(
                    required = true,
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = EmailVerificationRequestDto.class),
                            examples = {
                                    @ExampleObject(
                                            name = "1. 인증번호 발송",
                                            summary = "1. 인증번호 발송",
                                            description = "기본 예시. email과 purpose SIGNUP만 보낸다. "
                                                    + "verificationCode는 넣지 않는다. 성공은 201이고 증표는 없다.",
                                            value = "{\"email\":\"user@example.com\",\"purpose\":\"SIGNUP\"}"),
                                    @ExampleObject(
                                            name = "2. 인증번호 확인",
                                            summary = "2. 인증번호 확인",
                                            description = "같은 email과 SIGNUP을 유지한다. "
                                                    + "verificationCode의 123456은 자리표시자다. "
                                                    + "발송한 주소의 실제 이메일함에서 받은 6자리로 바꾼다. "
                                                    + "성공은 200이고 증표가 있다.",
                                            value = "{\"email\":\"user@example.com\",\"purpose\":\"SIGNUP\","
                                                    + "\"verificationCode\":\"123456\"}"),
                                    @ExampleObject(
                                            name = "PASSWORD_RESET 발송",
                                            summary = "PASSWORD_RESET 발송",
                                            description = "email과 purpose만 보낸다. verificationCode는 넣지 않는다. "
                                                    + "성공은 201이고 verificationToken은 없다.",
                                            value = "{\"email\":\"user@example.com\",\"purpose\":\"PASSWORD_RESET\"}"),
                                    @ExampleObject(
                                            name = "PASSWORD_RESET 확인",
                                            summary = "PASSWORD_RESET 확인",
                                            description = "verificationCode만 확인 요청에 넣는다. "
                                                    + "123456은 자리표시자다. 성공 200의 verificationToken을 "
                                                    + "비밀번호 재설정 POST에 넣는다.",
                                            value = "{\"email\":\"user@example.com\",\"purpose\":\"PASSWORD_RESET\","
                                                    + "\"verificationCode\":\"123456\"}"),
                                    @ExampleObject(
                                            name = "PASSWORD_CHANGE 발송",
                                            summary = "PASSWORD_CHANGE 발송",
                                            description = "email과 purpose만 보낸다. verificationCode는 넣지 않는다. "
                                                    + "성공은 201이고 verificationToken은 없다.",
                                            value = "{\"email\":\"user@example.com\",\"purpose\":\"PASSWORD_CHANGE\"}"),
                                    @ExampleObject(
                                            name = "PASSWORD_CHANGE 확인",
                                            summary = "PASSWORD_CHANGE 확인",
                                            description = "verificationCode만 확인 요청에 넣는다. "
                                                    + "123456은 자리표시자다. 성공 200의 verificationToken을 "
                                                    + "비밀번호 변경 PATCH에 넣는다.",
                                            value = "{\"email\":\"user@example.com\",\"purpose\":\"PASSWORD_CHANGE\","
                                                    + "\"verificationCode\":\"123456\"}"),
                                    @ExampleObject(
                                            name = "WITHDRAW 발송",
                                            summary = "WITHDRAW 발송",
                                            description = "로그인 회원의 email과 purpose WITHDRAW만 보낸다. "
                                                    + "verificationCode는 넣지 않는다. 성공은 201이고 verificationToken은 없다.",
                                            value = "{\"email\":\"user@example.com\",\"purpose\":\"WITHDRAW\"}"),
                                    @ExampleObject(
                                            name = "WITHDRAW 확인",
                                            summary = "WITHDRAW 확인",
                                            description = "verificationCode만 확인 요청에 넣는다. "
                                                    + "123456은 자리표시자다. 성공 200의 verificationToken과 "
                                                    + "현재 비밀번호를 DELETE /api/v1/users/{userId}에 넣는다. 성공은 204다.",
                                            value = "{\"email\":\"user@example.com\",\"purpose\":\"WITHDRAW\","
                                                    + "\"verificationCode\":\"123456\"}")
                            }))
            @Valid @RequestBody EmailVerificationRequestDto request) {
        EmailVerificationResponseDto body = emailVerificationService.createEmailVerification(request);
        HttpStatus status = request.confirmationRequested() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(body);
    }
}
