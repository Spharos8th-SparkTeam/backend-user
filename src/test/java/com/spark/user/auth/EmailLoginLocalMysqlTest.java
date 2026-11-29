package com.spark.user.auth;

import com.jayway.jsonpath.JsonPath;
import com.spark.user.auth.dto.request.AuthLoginRequestDto;
import com.spark.user.auth.service.AuthService;
import com.spark.user.common.crypto.OneWayHasher;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.email.EmailSender;
import com.spark.user.member.entity.Member;
import jakarta.servlet.ServletException;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@Tag("local-mysql")
class EmailLoginLocalMysqlTest {

    private static final String SERVICE = "a1000001-0000-4000-8000-000000000001";
    private static final String PRIVACY = "a1000001-0000-4000-8000-000000000002";
    private static final String PAYMENT = "a1000001-0000-4000-8000-000000000003";
    private static final String PASSWORD = "Password123!";
    private static final String REQUIRED_AGREEMENTS = """
            [
              {"termsId":"%s","agreed":true},
              {"termsId":"%s","agreed":true},
              {"termsId":"%s","agreed":true}
            ]
            """.formatted(SERVICE, PRIVACY, PAYMENT);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private AuthService authService;

    @Autowired
    private OneWayHasher oneWayHasher;

    @MockitoBean
    private EmailSender emailSender;

    private final AtomicReference<String> sentCode = new AtomicReference<>();
    private final List<String> emails = new ArrayList<>();

    @BeforeEach
    void captureSentCode() {
        sentCode.set(null);
        lenient().doAnswer(invocation -> {
            sentCode.set(invocation.getArgument(3));
            return null;
        }).when(emailSender).sendVerificationCode(any(), any(), any(), any());
    }

    @AfterEach
    void deleteFixtures() {
        for (String email : emails) {
            deleteEmail(email);
        }
        emails.clear();
    }

    @Test
    void acceptsPasswordStoredAtSignup() throws Exception {
        String email = signUp();

        Member member = authService.authenticateEmailLogin(new AuthLoginRequestDto(email, PASSWORD));

        String memberUuid = memberUuid(email);
        String passwordHash = jdbcTemplate.queryForObject(
                "SELECT password_hash FROM member_credential WHERE member_uuid = ?",
                String.class,
                memberUuid);
        assertThat(member.getMemberUuid().toString()).isEqualTo(memberUuid);
        assertThat(member.getEmail()).isEqualTo(email);
        assertThat(oneWayHasher.matches(PASSWORD, passwordHash)).isTrue();
        assertThat(passwordHash).doesNotContain(PASSWORD);
    }

    @Test
    void rejectsWrongPasswordAndUnknownEmailWithTheSameError() throws Exception {
        String email = signUp();
        String unknownEmail = "missing-" + UUID.randomUUID() + "@example.com";

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content(loginJson(email, "wrong-password")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value(4100))
                .andExpect(jsonPath("$.message").value("이메일 또는 비밀번호가 올바르지 않습니다."))
                .andExpect(content().string(not(containsString("wrong-password"))));

        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content(loginJson(unknownEmail, PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.status").value(401))
                .andExpect(jsonPath("$.code").value(4100))
                .andExpect(jsonPath("$.message").value("이메일 또는 비밀번호가 올바르지 않습니다."));
    }

    @Test
    void rejectsSuspendedAndWithdrawnMembersAfterPasswordMatches() throws Exception {
        String email = signUp();

        jdbcTemplate.update(
                """
                UPDATE member
                SET status = 'SUSPENDED', suspended_until = DATE_SUB(NOW(6), INTERVAL 1 DAY)
                WHERE email = ?
                """,
                email);
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content(loginJson(email, "wrong-password")))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4100));
        assertLoginError(email, PASSWORD, ErrorCode.MEMBER_SUSPENDED);

        jdbcTemplate.update(
                "UPDATE member SET status = 'WITHDRAWN', withdrawn_at = CURRENT_TIMESTAMP(6) WHERE email = ?",
                email);
        assertLoginError(email, PASSWORD, ErrorCode.MEMBER_WITHDRAWN);
    }

    @Test
    void rejectsMemberWithoutPasswordCredential() throws Exception {
        String email = signUp();
        jdbcTemplate.update("""
                DELETE credential
                FROM member_credential credential
                JOIN member ON member.member_uuid = credential.member_uuid
                WHERE member.email = ?
                """, email);

        assertLoginError(email, PASSWORD, ErrorCode.INVALID_EMAIL_OR_PASSWORD);
        assertThat(credentialCount(email)).isZero();
    }

    @Test
    void doesNotReturnSuccessProfileBeforeTokenIssuance() throws Exception {
        String email = signUp();

        assertThatThrownBy(() -> mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content(loginJson(email, PASSWORD)))
                .andReturn())
                .isInstanceOf(ServletException.class)
                .cause()
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("로그인 토큰 발급이 연결되지 않았습니다.");
    }

    private void assertLoginError(String email, String password, ErrorCode errorCode) {
        assertThatThrownBy(() -> authService.authenticateEmailLogin(new AuthLoginRequestDto(email, password)))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(errorCode);
    }

    private String signUp() throws Exception {
        String email = "login-it-" + UUID.randomUUID() + "@example.com";
        emails.add(email);
        String nickname = "n" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","purpose":"SIGNUP"}
                                """.formatted(email)))
                .andExpect(status().isCreated());
        String body = mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","purpose":"SIGNUP","verificationCode":"%s"}
                                """.formatted(email, sentCode.get())))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String token = JsonPath.read(body, "$.verificationToken");
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content("""
                                {
                                  "email": "%s",
                                  "verificationToken": "%s",
                                  "nickname": "%s",
                                  "password": "%s",
                                  "preferredLanguage": "ko",
                                  "agreements": %s
                                }
                                """.formatted(email, token, nickname, PASSWORD, REQUIRED_AGREEMENTS)))
                .andExpect(status().isCreated());
        return email;
    }

    private static String loginJson(String email, String password) {
        return """
                {"email":"%s","password":"%s"}
                """.formatted(email, password);
    }

    private String memberUuid(String email) {
        return jdbcTemplate.queryForObject(
                "SELECT member_uuid FROM member WHERE email = ?",
                String.class,
                email);
    }

    private long credentialCount(String email) {
        Long count = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM member_credential credential
                JOIN member ON member.member_uuid = credential.member_uuid
                WHERE member.email = ?
                """,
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
