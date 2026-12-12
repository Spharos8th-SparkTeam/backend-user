package com.spark.user.email;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.mail.javamail.JavaMailSenderImpl;

import java.util.Properties;

@Configuration
public class EmailSenderConfig {

    @Bean
    public EmailSender emailSender(Environment environment) {
        String host = environment.getProperty("MAIL_HOST");
        if (host == null || host.isBlank()) {
            return new UnconfiguredEmailSender();
        }
        String fromAddress = environment.getProperty("MAIL_FROM");
        if (fromAddress == null || fromAddress.isBlank()) {
            throw new IllegalStateException("메일 발신 주소가 없습니다.");
        }
        String username = blankToNull(environment.getProperty("MAIL_USERNAME"));
        String password = environment.getProperty("MAIL_PASSWORD");
        if (username != null && (password == null || password.isBlank())) {
            throw new IllegalStateException("MAIL_PASSWORD 설정이 없습니다.");
        }
        // 계정 비밀번호를 TLS 없는 SMTP로 보내지 않는다.
        boolean starttls = isTrue(environment.getProperty("MAIL_SMTP_STARTTLS"));
        if (username != null && !starttls) {
            throw new IllegalStateException("MAIL_SMTP_STARTTLS 설정이 true가 아닙니다.");
        }
        JavaMailSenderImpl sender = new JavaMailSenderImpl();
        sender.setHost(host);
        sender.setPort(parsePort(environment.getProperty("MAIL_PORT")));
        sender.setDefaultEncoding("UTF-8");
        if (username != null) {
            sender.setUsername(username);
            sender.setPassword(password);
        }
        Properties properties = sender.getJavaMailProperties();
        properties.put("mail.transport.protocol", "smtp");
        properties.put("mail.smtp.auth", Boolean.toString(username != null));
        properties.put("mail.smtp.starttls.enable", Boolean.toString(starttls));
        properties.put("mail.smtp.starttls.required", Boolean.toString(starttls));
        properties.put("mail.smtp.connectiontimeout", "5000");
        properties.put("mail.smtp.timeout", "5000");
        properties.put("mail.smtp.writetimeout", "5000");
        return new SmtpEmailSender(sender, fromAddress);
    }

    private static String blankToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value;
    }

    private static boolean isTrue(String value) {
        return value != null && "true".equalsIgnoreCase(value.trim());
    }

    private static int parsePort(String port) {
        if (port == null || port.isBlank()) {
            return 587;
        }
        return Integer.parseInt(port);
    }
}
