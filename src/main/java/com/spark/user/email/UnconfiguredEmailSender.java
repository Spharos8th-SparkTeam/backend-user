package com.spark.user.email;

import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

// 발송 호스트와 발신 주소가 정해지기 전에는 메일을 보내지 않는다.
@Component
public class UnconfiguredEmailSender implements EmailSender {

    @Override
    public void sendVerificationCode(
            String email,
            String purpose,
            LocalDateTime expiresAt,
            String verificationCode) {
        throw new IllegalStateException("이메일 발송 설정이 없습니다.");
    }
}
