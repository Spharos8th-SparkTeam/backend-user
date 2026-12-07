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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@Tag("local-mysql")
class PasswordResetLocalMysqlTest {

    private static final String SERVICE = "a1000001-0000-4000-8000-000000000001";
    private static final String PRIVACY = "a1000001-0000-4000-8000-000000000002";
    private static final String PAYMENT = "a1000001-0000-4000-8000-000000000003";
    private static final String PASSWORD = "Password123!";
    private static final String RESET_PASSWORD = "ResetPassword1!";
    private static final String CHANGED_PASSWORD = "ChangedPassword1!";
    private static final String REQUIRED_AGREEMENTS = """
            [
              {"termsId":"%s","agreed":true},
              {"termsId":"%s","agreed":true},
              {"termsId":"%s","agreed":true}
            ]
            """.formatted(SERVICE, PRIVACY, PAYMENT);

    @DynamicPropertySource
    static void jwtProperties(DynamicPropertyRegistry registry) {
        LoginJwtTestSupport.registerConnected(registry);
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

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
    }

    @Test
    void resetAndChangeRejectWrongProofThenAcceptNewPasswordOnce() throws Exception {
        String email = signUp();

        String resetToken = verificationToken(email, "PASSWORD_RESET");
        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType("application/json")
                        .content(resetJson(email, resetToken, "short")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4013));
        login(email, PASSWORD, 200);

        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType("application/json")
                        .content(resetJson(email, "wrong-token", RESET_PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        login(email, PASSWORD, 200);

        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType("application/json")
                        .content(resetJson(email, resetToken, RESET_PASSWORD)))
                .andExpect(status().isNoContent());
        login(email, PASSWORD, 401);
        String authorization = login(email, RESET_PASSWORD, 200);

        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType("application/json")
                        .content(resetJson(email, resetToken, CHANGED_PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4006));
        login(email, RESET_PASSWORD, 200);

        String changeToken = verificationToken(email, "PASSWORD_CHANGE");
        mockMvc.perform(patch("/api/v1/auth/password")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(changeJson(RESET_PASSWORD, "short", changeToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4013));
        login(email, RESET_PASSWORD, 200);

        mockMvc.perform(patch("/api/v1/auth/password")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(changeJson("wrong-password", CHANGED_PASSWORD, "wrong-token")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        mockMvc.perform(patch("/api/v1/auth/password")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(changeJson("wrong-password", CHANGED_PASSWORD, changeToken)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4100));
        login(email, RESET_PASSWORD, 200);

        mockMvc.perform(patch("/api/v1/auth/password")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(changeJson(RESET_PASSWORD, CHANGED_PASSWORD, changeToken)))
                .andExpect(status().isNoContent());
        login(email, RESET_PASSWORD, 401);
        login(email, CHANGED_PASSWORD, 200);

        mockMvc.perform(patch("/api/v1/auth/password")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(changeJson(CHANGED_PASSWORD, "AnotherPass1!", changeToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4006));
        login(email, CHANGED_PASSWORD, 200);
    }

    private String signUp() throws Exception {
        String email = "password-it-" + UUID.randomUUID() + "@example.com";
        emails.add(email);
        String token = verificationToken(email, "SIGNUP");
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

    private String login(String email, String password, int status) throws Exception {
        var actions = mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, password)))
                .andExpect(status().is(status));
        if (status == 401) {
            actions.andExpect(jsonPath("$.code").value(4100));
            return null;
        }
        MvcResult result = actions
                .andExpect(header().string("Authorization", startsWith("Bearer ")))
                .andReturn();
        return result.getResponse().getHeader("Authorization");
    }

    private static String resetJson(String email, String token, String password) {
        return """
                {"email":"%s","verificationToken":"%s","password":"%s"}
                """.formatted(email, token, password);
    }

    private static String changeJson(String currentPassword, String password, String token) {
        return """
                {"currentPassword":"%s","password":"%s","verificationToken":"%s"}
                """.formatted(currentPassword, password, token);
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
