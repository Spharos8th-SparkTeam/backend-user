package com.spark.user.email;

import java.time.LocalDateTime;

// MAIL_HOST가 없으면 메일을 보내지 않는다.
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
