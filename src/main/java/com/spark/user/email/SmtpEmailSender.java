package com.spark.user.email;

import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.time.LocalDateTime;

@Slf4j
public class SmtpEmailSender implements EmailSender {

    private final JavaMailSender mailSender;
    private final String fromAddress;

    public SmtpEmailSender(JavaMailSender mailSender, String fromAddress) {
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
    }

    JavaMailSenderImpl javaMailSender() {
        return (JavaMailSenderImpl) mailSender;
    }

    @Override
    public void sendVerificationCode(
            String email,
            String purpose,
            LocalDateTime expiresAt,
            String verificationCode) {
        SimpleMailMessage message = new SimpleMailMessage();
        message.setFrom(fromAddress);
        message.setTo(email);
        message.setSubject("이메일 인증번호");
        message.setText("""
                인증번호: %s
                용도: %s
                만료 시각: %s
                """.formatted(verificationCode, purpose, expiresAt));
        try {
            mailSender.send(message);
        } catch (MailException exception) {
            // 예외 메시지에 인증번호 본문이 섞이므로 원인 객체는 남기지 않는다.
            log.error("이메일 발송 실패. exceptionType={}", exception.getClass().getSimpleName());
            throw new IllegalStateException("이메일 발송에 실패했습니다.");
        }
    }
}
