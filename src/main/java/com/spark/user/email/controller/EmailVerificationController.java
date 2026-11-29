package com.spark.user.email.controller;

import com.spark.user.email.dto.request.EmailVerificationRequestDto;
import com.spark.user.email.dto.response.EmailVerificationResponseDto;
import com.spark.user.email.service.EmailVerificationService;
import io.swagger.v3.oas.annotations.Operation;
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
            description = "현재 공개 인증은 SIGNUP만 처리한다. "
                    + "PASSWORD_RESET, PASSWORD_CHANGE, WITHDRAW는 발송·확인 전에 거절하고 메일을 보내지 않는다. "
                    + "verificationCode가 없으면 발송(201), 있으면 확인(200)이다. "
                    + "SIGNUP 확인이 성공하면 일회용 verificationToken을 반환한다. 발송 응답에는 포함하지 않는다. "
                    + "SIGNUP은 재발송 간격, 시간당 발송 한도, 인증번호 실패 횟수를 넘기면 429이다. "
                    + "인증번호와 증표 원문은 DB와 로그에 남기지 않는다. "
                    + "MAIL_HOST가 있으면 SMTP로 보내고, 없으면 발송은 저장하지 않고 실패한다.")
    @ApiResponses({
            @ApiResponse(responseCode = "201", description = "인증번호 발송"),
            @ApiResponse(responseCode = "200", description = "인증번호 확인"),
            @ApiResponse(responseCode = "429", description = "SIGNUP 발송 간격, 시간당 발송 한도, 인증 시도 제한")
    })
    public ResponseEntity<EmailVerificationResponseDto> createEmailVerification(
            @Valid @RequestBody EmailVerificationRequestDto request) {
        EmailVerificationResponseDto body = emailVerificationService.createEmailVerification(request);
        HttpStatus status = request.confirmationRequested() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(body);
    }
}
