package com.spark.user.email;

import java.time.LocalDateTime;

public interface EmailSender {

    void sendVerificationCode(String email, String purpose, LocalDateTime expiresAt, String verificationCode);
}
