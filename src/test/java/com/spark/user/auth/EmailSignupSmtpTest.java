package com.spark.user.auth;

import com.icegreen.greenmail.util.GreenMail;
import com.icegreen.greenmail.util.ServerSetup;
import com.jayway.jsonpath.JsonPath;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@Tag("local-smtp")
class EmailSignupSmtpTest {

    private static final Pattern CODE_PATTERN = Pattern.compile("인증번호: (\\d{6})");
    private static final String SERVICE = "a1000001-0000-4000-8000-000000000001";
    private static final String PRIVACY = "a1000001-0000-4000-8000-000000000002";
    private static final String PAYMENT = "a1000001-0000-4000-8000-000000000003";
    private static final String REQUIRED_AGREEMENTS = """
            [
              {"termsId":"%s","agreed":true},
              {"termsId":"%s","agreed":true},
              {"termsId":"%s","agreed":true}
            ]
            """.formatted(SERVICE, PRIVACY, PAYMENT);

    private static GreenMail greenMail;

    @DynamicPropertySource
    static void mailProperties(DynamicPropertyRegistry registry) {
        if (greenMail == null) {
            greenMail = new GreenMail(new ServerSetup(0, "127.0.0.1", ServerSetup.PROTOCOL_SMTP));
            greenMail.start();
        }
        registry.add("MAIL_HOST", () -> "127.0.0.1");
        registry.add("MAIL_PORT", () -> Integer.toString(greenMail.getSmtp().getPort()));
        registry.add("MAIL_FROM", () -> "noreply@localhost");
        // 환경에 Dev 계정이 있어도 이 검증은 인증 없는 로컬 수신함으로 유지한다.
        registry.add("MAIL_USERNAME", () -> "");
        registry.add("MAIL_PASSWORD", () -> "");
        registry.add("MAIL_SMTP_STARTTLS", () -> "false");
    }

    @AfterAll
    static void stopMail() {
        if (greenMail != null) {
            greenMail.stop();
        }
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final List<String> emails = new ArrayList<>();

    @BeforeEach
    void resetInbox() throws Exception {
        greenMail.purgeEmailFromAllMailboxes();
    }

    @AfterEach
    void deleteFixtures() {
        for (String email : emails) {
            deleteEmail(email);
        }
        emails.clear();
    }

    @Test
    void signupUsesCodeReceivedFromLocalSmtp() throws Exception {
        String email = email();

        mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","purpose":"SIGNUP"}
                                """.formatted(email)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.verificationToken").doesNotExist());

        assertThat(greenMail.waitForIncomingEmail(10_000, 1)).isTrue();
        MimeMessage[] messages = greenMail.getReceivedMessages();
        assertThat(messages).hasSize(1);
        assertThat(messages[0].getAllRecipients()[0].toString()).contains(email);
        assertThat(messages[0].getSubject()).isEqualTo("이메일 인증번호");
        String mailBody = messages[0].getContent().toString();
        assertThat(mailBody).contains("용도: SIGNUP");
        assertThat(mailBody).doesNotContain("Password123!");
        String code = verificationCode(mailBody);

        String confirmBody = mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","purpose":"SIGNUP","verificationCode":"%s"}
                                """.formatted(email, code)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verificationToken").isNotEmpty())
                .andExpect(content().string(not(containsString(code))))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String token = JsonPath.read(confirmBody, "$.verificationToken");

        String body = mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(email, token)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.nickname").isNotEmpty())
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(content().string(not(containsString(token))))
                .andExpect(content().string(not(containsString(code))))
                .andReturn()
                .getResponse()
                .getContentAsString();

        String nickname = JsonPath.read(body, "$.nickname");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT nickname FROM member WHERE email = ?",
                String.class,
                email)).isEqualTo(nickname);
        assertThat(memberCount(email)).isEqualTo(1L);
    }

    private static String verificationCode(String mailBody) {
        Matcher matcher = CODE_PATTERN.matcher(mailBody);
        assertThat(matcher.find()).isTrue();
        return matcher.group(1);
    }

    private static String signupJson(String email, String verificationToken) {
        return """
                {
                  "email": "%s",
                  "verificationToken": "%s",
                  "password": "Password123!",
                  "preferredLanguage": "ko",
                  "agreements": %s
                }
                """.formatted(email, verificationToken, REQUIRED_AGREEMENTS);
    }

    private String email() {
        String email = "signup-smtp-" + UUID.randomUUID() + "@example.com";
        emails.add(email);
        return email;
    }

    private long memberCount(String email) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM member WHERE email = ?",
                Long.class,
                email);
        return count == null ? 0L : count;
    }

    private void deleteEmail(String email) {
        List<String> memberUuids = jdbcTemplate.queryForList(
                "SELECT member_uuid FROM member WHERE email = ?",
                String.class,
                email);
        for (String memberUuid : memberUuids) {
            jdbcTemplate.update("DELETE FROM member_terms_agreement WHERE member_uuid = ?", memberUuid);
            jdbcTemplate.update("DELETE FROM member_credential WHERE member_uuid = ?", memberUuid);
        }
        jdbcTemplate.update("DELETE FROM member WHERE email = ?", email);
        jdbcTemplate.update("DELETE FROM email_challenge WHERE email = ?", email);
        jdbcTemplate.update("DELETE FROM email_verification_limit WHERE email = ?", email);
    }
}
