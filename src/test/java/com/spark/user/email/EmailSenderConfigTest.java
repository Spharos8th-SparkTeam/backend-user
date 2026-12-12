package com.spark.user.email;

import org.junit.jupiter.api.Test;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmailSenderConfigTest {

    private static final String HOST = "smtp.example.com";
    private static final String FROM = "noreply@example.com";
    private static final String USERNAME = "smtp-user";
    private static final String PASSWORD = "smtp-secret-value";

    private final EmailSenderConfig config = new EmailSenderConfig();

    @Test
    void missingStarttlsFailsWhenAccountIsSet() {
        assertStarttlsRejected(accountEnvironment(null), null);
    }

    @Test
    void falseStarttlsFailsWhenAccountIsSet() {
        assertStarttlsRejected(accountEnvironment("false"), "false");
    }

    @Test
    void invalidStarttlsFailsWhenAccountIsSet() {
        assertStarttlsRejected(accountEnvironment("yes"), "yes");
    }

    @Test
    void accountWithoutPasswordFailsWithoutRevealingAccount() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("MAIL_HOST", HOST)
                .withProperty("MAIL_FROM", FROM)
                .withProperty("MAIL_USERNAME", USERNAME)
                .withProperty("MAIL_SMTP_STARTTLS", "true");

        assertThatThrownBy(() -> config.emailSender(environment))
                .isInstanceOf(IllegalStateException.class)
                .satisfies(thrown -> assertThat(thrown.getMessage())
                        .contains("MAIL_PASSWORD")
                        .doesNotContain(USERNAME));
    }

    @Test
    void accountWithStarttlsEnablesAuthAndRequiredStarttls() {
        EmailSender sender = config.emailSender(accountEnvironment("true"));

        JavaMailSenderImpl mailSender = ((SmtpEmailSender) sender).javaMailSender();
        assertThat(mailSender.getJavaMailProperties())
                .containsEntry("mail.smtp.auth", "true")
                .containsEntry("mail.smtp.starttls.enable", "true")
                .containsEntry("mail.smtp.starttls.required", "true");
        assertThat(mailSender.getUsername()).isEqualTo(USERNAME);
        assertThat(mailSender.getPassword()).isNotBlank();
    }

    @Test
    void missingHostUsesUnconfiguredSender() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("MAIL_USERNAME", USERNAME)
                .withProperty("MAIL_PASSWORD", PASSWORD);

        assertThat(config.emailSender(environment)).isInstanceOf(UnconfiguredEmailSender.class);
    }

    @Test
    void hostWithoutAccountDisablesAuthAndStarttls() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("MAIL_HOST", HOST)
                .withProperty("MAIL_FROM", FROM);

        EmailSender sender = config.emailSender(environment);

        JavaMailSenderImpl mailSender = ((SmtpEmailSender) sender).javaMailSender();
        assertThat(mailSender.getUsername()).isNull();
        assertThat(mailSender.getPassword()).isNull();
        assertThat(mailSender.getJavaMailProperties())
                .containsEntry("mail.smtp.auth", "false")
                .containsEntry("mail.smtp.starttls.enable", "false")
                .containsEntry("mail.smtp.starttls.required", "false");
    }

    private MockEnvironment accountEnvironment(String starttls) {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("MAIL_HOST", HOST)
                .withProperty("MAIL_FROM", FROM)
                .withProperty("MAIL_USERNAME", USERNAME)
                .withProperty("MAIL_PASSWORD", PASSWORD);
        if (starttls != null) {
            environment.setProperty("MAIL_SMTP_STARTTLS", starttls);
        }
        return environment;
    }

    private void assertStarttlsRejected(MockEnvironment environment, String rejectedValue) {
        assertThatThrownBy(() -> config.emailSender(environment))
                .isInstanceOf(IllegalStateException.class)
                .satisfies(thrown -> {
                    String message = thrown.getMessage();
                    assertThat(message).contains("MAIL_SMTP_STARTTLS");
                    assertThat(message).doesNotContain(USERNAME);
                    assertThat(message).doesNotContain(PASSWORD);
                    if (rejectedValue != null) {
                        assertThat(message).doesNotContain(rejectedValue);
                    }
                });
    }
}
