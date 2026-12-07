package com.spark.user.auth;

import com.jayway.jsonpath.JsonPath;
import com.spark.user.email.EmailSender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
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
        registry.add("spring.datasource.url", () -> requiredEnv("DB_URL"));
        registry.add("spring.datasource.username", PasswordResetLocalMysqlTest::databaseUsername);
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

    @Test
    void wrongPurposeAndMismatchedEmailStay4004UntilMatchingProof() throws Exception {
        String email = signUp();
        String signupToken = latestSignupToken;
        String otherEmail = signUp();
        String resetToken = verificationToken(email, "PASSWORD_RESET");
        String changeToken = verificationToken(email, "PASSWORD_CHANGE");
        String otherChangeToken = verificationToken(otherEmail, "PASSWORD_CHANGE");
        String authorization = login(email, PASSWORD, 200);
        String hashBefore = passwordHash(email);

        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType("application/json")
                        .content(resetJson(email, signupToken, RESET_PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType("application/json")
                        .content(resetJson(email, changeToken, RESET_PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType("application/json")
                        .content(resetJson(otherEmail, resetToken, RESET_PASSWORD)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        assertThat(passwordHash(email)).isEqualTo(hashBefore);
        assertThat(proofMemberUuid(email, "PASSWORD_RESET")).isNull();

        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType("application/json")
                        .content(resetJson(email, resetToken, RESET_PASSWORD)))
                .andExpect(status().isNoContent());
        assertThat(proofMemberUuid(email, "PASSWORD_RESET")).isNotBlank();
        login(email, PASSWORD, 401);
        authorization = login(email, RESET_PASSWORD, 200);

        mockMvc.perform(patch("/api/v1/auth/password")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(changeJson(RESET_PASSWORD, CHANGED_PASSWORD, signupToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        mockMvc.perform(patch("/api/v1/auth/password")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(changeJson(RESET_PASSWORD, CHANGED_PASSWORD, resetToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        mockMvc.perform(patch("/api/v1/auth/password")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(changeJson(RESET_PASSWORD, CHANGED_PASSWORD, otherChangeToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        assertThat(passwordHash(email)).isNotEqualTo(hashBefore);
        String hashAfterReset = passwordHash(email);
        assertThat(proofMemberUuid(email, "PASSWORD_CHANGE")).isNull();

        mockMvc.perform(patch("/api/v1/auth/password")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(changeJson("wrong-password", CHANGED_PASSWORD, changeToken)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4100));
        mockMvc.perform(patch("/api/v1/auth/password")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(changeJson(RESET_PASSWORD, "short", changeToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4013));
        assertThat(passwordHash(email)).isEqualTo(hashAfterReset);
        assertThat(proofMemberUuid(email, "PASSWORD_CHANGE")).isNull();

        mockMvc.perform(patch("/api/v1/auth/password")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(changeJson(RESET_PASSWORD, CHANGED_PASSWORD, changeToken)))
                .andExpect(status().isNoContent());
        assertThat(proofMemberUuid(email, "PASSWORD_CHANGE")).isNotBlank();
        login(email, CHANGED_PASSWORD, 200);
    }

    @Test
    void publicResetHidesMissingSuspendedAndWithdrawn() throws Exception {
        MvcResult missing = resetResult("missing-" + UUID.randomUUID() + "@example.com", null);
        assertThat(missing.getResponse().getStatus()).isEqualTo(401);
        assertThat(errorCode(missing)).isEqualTo(4100);
        String message = JsonPath.read(missing.getResponse().getContentAsString(), "$.message");

        String suspendedEmail = signUp();
        String suspendedToken = verificationToken(suspendedEmail, "PASSWORD_RESET");
        String suspendedHash = passwordHash(suspendedEmail);
        jdbcTemplate.update("UPDATE member SET status = 'SUSPENDED' WHERE email = ?", suspendedEmail);
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(suspendedEmail, PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4101));
        MvcResult suspended = resetResult(suspendedEmail, suspendedToken);
        assertSamePublicFailure(missing, suspended, message);
        assertThat(proofMemberUuid(suspendedEmail, "PASSWORD_RESET")).isNull();
        assertThat(passwordHash(suspendedEmail)).isEqualTo(suspendedHash);

        String withdrawnEmail = signUp();
        String hashBefore = passwordHash(withdrawnEmail);
        String withdrawnToken = verificationToken(withdrawnEmail, "PASSWORD_RESET");
        jdbcTemplate.update(
                "UPDATE member SET status = 'WITHDRAWN', withdrawn_at = CURRENT_TIMESTAMP(6) WHERE email = ?",
                withdrawnEmail);
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(withdrawnEmail, PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4102));
        MvcResult withdrawn = resetResult(withdrawnEmail, withdrawnToken);
        assertSamePublicFailure(missing, withdrawn, message);
        assertThat(proofMemberUuid(withdrawnEmail, "PASSWORD_RESET")).isNull();
        assertThat(passwordHash(withdrawnEmail)).isEqualTo(hashBefore);
    }

    @Test
    void authenticatedChangeKeepsStatusErrorsAndProof() throws Exception {
        String email = signUp();
        String authorization = login(email, PASSWORD, 200);
        String changeToken = verificationToken(email, "PASSWORD_CHANGE");
        String hashBefore = passwordHash(email);
        jdbcTemplate.update("UPDATE member SET status = 'SUSPENDED' WHERE email = ?", email);

        mockMvc.perform(patch("/api/v1/auth/password")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(changeJson(PASSWORD, CHANGED_PASSWORD, changeToken)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4101));
        assertThat(passwordHash(email)).isEqualTo(hashBefore);
        assertThat(proofMemberUuid(email, "PASSWORD_CHANGE")).isNull();

        jdbcTemplate.update(
                "UPDATE member SET status = 'WITHDRAWN', withdrawn_at = CURRENT_TIMESTAMP(6) WHERE email = ?",
                email);
        mockMvc.perform(patch("/api/v1/auth/password")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(changeJson(PASSWORD, CHANGED_PASSWORD, changeToken)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4102));
        assertThat(passwordHash(email)).isEqualTo(hashBefore);
        assertThat(proofMemberUuid(email, "PASSWORD_CHANGE")).isNull();

        jdbcTemplate.update(
                "UPDATE member SET status = 'ACTIVE', suspended_until = NULL, withdrawn_at = NULL WHERE email = ?",
                email);
        mockMvc.perform(patch("/api/v1/auth/password")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content(changeJson(PASSWORD, CHANGED_PASSWORD, changeToken)))
                .andExpect(status().isNoContent());
        login(email, CHANGED_PASSWORD, 200);
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void concurrentResetConsumesOneProof() throws Exception {
        String email = signUp();
        String token = verificationToken(email, "PASSWORD_RESET");
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<MvcResult> first = pool.submit(() -> resetResult(email, token, "RacePassword1!"));
            Future<MvcResult> second = pool.submit(() -> resetResult(email, token, "RacePassword2!"));
            MvcResult firstResult = first.get(20, TimeUnit.SECONDS);
            MvcResult secondResult = second.get(20, TimeUnit.SECONDS);
            assertThat(List.of(
                    firstResult.getResponse().getStatus(),
                    secondResult.getResponse().getStatus()))
                    .containsExactlyInAnyOrder(204, 400);
            List<Integer> codes = new ArrayList<>();
            codes.add(errorCode(firstResult));
            codes.add(errorCode(secondResult));
            assertThat(codes).containsOnlyOnce(4006);
        } finally {
            pool.shutdownNow();
        }
        assertThat(proofMemberUuid(email, "PASSWORD_RESET")).isNotBlank();
        int firstLogin = loginStatus(email, "RacePassword1!");
        int secondLogin = loginStatus(email, "RacePassword2!");
        assertThat(List.of(firstLogin, secondLogin)).containsExactlyInAnyOrder(200, 401);
        login(email, PASSWORD, 401);
    }

    private String signUp() throws Exception {
        String email = "password-it-" + UUID.randomUUID() + "@example.com";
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

    private MvcResult resetResult(String email, String existingToken) throws Exception {
        String token = existingToken == null ? verificationToken(email, "PASSWORD_RESET") : existingToken;
        if (existingToken == null) {
            emails.add(email);
        }
        return resetResult(email, token, RESET_PASSWORD);
    }

    private MvcResult resetResult(String email, String token, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType("application/json")
                        .content(resetJson(email, token, password)))
                .andReturn();
    }

    private int loginStatus(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, password)))
                .andReturn()
                .getResponse()
                .getStatus();
    }

    private static Integer errorCode(MvcResult result) throws Exception {
        if (result.getResponse().getStatus() == 204) {
            return null;
        }
        Number code = JsonPath.read(result.getResponse().getContentAsString(), "$.code");
        return code.intValue();
    }

    private static void assertSamePublicFailure(MvcResult expected, MvcResult actual, String message)
            throws Exception {
        assertThat(actual.getResponse().getStatus()).isEqualTo(expected.getResponse().getStatus());
        assertThat(errorCode(actual)).isEqualTo(errorCode(expected));
        assertThat((String) JsonPath.read(actual.getResponse().getContentAsString(), "$.message"))
                .isEqualTo(message);
    }

    private String passwordHash(String email) {
        return jdbcTemplate.queryForObject(
                """
                SELECT c.password_hash
                FROM member_credential c
                JOIN member m ON m.member_uuid = c.member_uuid
                WHERE m.email = ?
                """,
                String.class,
                email);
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
