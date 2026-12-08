package com.spark.user.auth;

import com.jayway.jsonpath.JsonPath;
import com.spark.user.email.EmailSender;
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
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@Tag("local-mysql")
class WithdrawLocalMysqlTest {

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

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        LoginJwtTestSupport.registerConnected(registry);
        registry.add("spring.datasource.url", () -> requiredEnv("DB_URL"));
        registry.add("spring.datasource.username", WithdrawLocalMysqlTest::databaseUsername);
        registry.add("spring.datasource.password", () -> requiredEnv("DB_PASSWORD"));
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @MockitoBean
    private EmailSender emailSender;

    private final AtomicReference<String> sentCode = new AtomicReference<>();
    private final List<String> emails = new ArrayList<>();
    private String latestSignupToken;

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
    }

    @Test
    void wrongPurposeAndWrongPasswordDoNotWithdrawUntilMatchingProof() throws Exception {
        String email = signUp();
        MvcResult login = login(email, PASSWORD, 200);
        String authorization = login.getResponse().getHeader("Authorization");
        String userId = JsonPath.read(login.getResponse().getContentAsString(), "$.userId");
        String resetToken = verificationToken(email, "PASSWORD_RESET");

        mockMvc.perform(delete("/api/v1/users/" + userId)
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(withdrawJson(PASSWORD, latestSignupToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        mockMvc.perform(delete("/api/v1/users/" + userId)
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(withdrawJson(PASSWORD, resetToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        assertThat(memberStatus(email)).isEqualTo("ACTIVE");
        assertThat(withdrawnAt(email)).isNull();
        assertThat(proofMemberUuid(email, "PASSWORD_RESET")).isNull();

        String withdrawToken = verificationToken(email, "WITHDRAW");
        mockMvc.perform(delete("/api/v1/users/" + userId)
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(withdrawJson("wrong-password", withdrawToken)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4100));
        assertThat(memberStatus(email)).isEqualTo("ACTIVE");
        assertThat(withdrawnAt(email)).isNull();
        assertThat(proofMemberUuid(email, "WITHDRAW")).isNull();

        mockMvc.perform(delete("/api/v1/users/" + userId)
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(withdrawJson(PASSWORD, withdrawToken)))
                .andExpect(status().isNoContent());
        assertThat(memberStatus(email)).isEqualTo("WITHDRAWN");
        assertThat(withdrawnAt(email)).isNotNull();
        assertThat(proofMemberUuid(email, "WITHDRAW")).isNotBlank();

        mockMvc.perform(get("/api/v1/users/" + userId).header("Authorization", authorization))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4102));
        login(email, PASSWORD, 401);
    }

    private String signUp() throws Exception {
        String email = "withdraw-it-" + UUID.randomUUID() + "@example.com";
        emails.add(email);
        String token = verificationToken(email, "SIGNUP");
        latestSignupToken = token;
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content("""
                                {
                                  "email": "%s",
                                  "verificationToken": "%s",
                                  "password": "%s",
                                  "preferredLanguage": "ko",
                                  "agreements": %s
                                }
                                """.formatted(email, token, PASSWORD, REQUIRED_AGREEMENTS)))
                .andExpect(status().isCreated());
        return email;
    }

    private String verificationToken(String email, String purpose) throws Exception {
        mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","purpose":"%s"}
                                """.formatted(email, purpose)))
                .andExpect(status().isCreated());
        String code = sentCode.get();
        assertThat(code).hasSize(6);
        MvcResult result = mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","purpose":"%s","verificationCode":"%s"}
                                """.formatted(email, purpose, code)))
                .andExpect(status().isOk())
                .andReturn();
        String token = JsonPath.read(result.getResponse().getContentAsString(), "$.verificationToken");
        assertThat(token).isNotBlank();
        return token;
    }

    private MvcResult login(String email, String password, int expectedStatus) throws Exception {
        var actions = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, password)))
                .andExpect(status().is(expectedStatus));
        if (expectedStatus == 401) {
            actions.andExpect(jsonPath("$.code").value(4102));
            return actions.andReturn();
        }
        return actions
                .andExpect(header().string("Authorization", startsWith("Bearer ")))
                .andReturn();
    }

    private static String withdrawJson(String currentPassword, String token) {
        return """
                {"currentPassword":"%s","verificationToken":"%s"}
                """.formatted(currentPassword, token);
    }

    private String memberStatus(String email) {
        return jdbcTemplate.queryForObject("SELECT status FROM member WHERE email = ?", String.class, email);
    }

    private Object withdrawnAt(String email) {
        return jdbcTemplate.queryForObject("SELECT withdrawn_at FROM member WHERE email = ?", Object.class, email);
    }

    private String proofMemberUuid(String email, String purpose) {
        return jdbcTemplate.query(
                """
                SELECT member_uuid
                FROM email_challenge
                WHERE email = ? AND purpose = ?
                ORDER BY id DESC
                LIMIT 1
                """,
                resultSet -> resultSet.next() ? resultSet.getString(1) : null,
                email,
                purpose);
    }

    private static String requiredEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " 가 없습니다.");
        }
        return value;
    }

    private static String databaseUsername() {
        String username = System.getenv("DB_USERNAME");
        if (username == null || username.isBlank()) {
            return "root";
        }
        return username;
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
