package com.spark.user.auth;

import com.spark.user.auth.google.GoogleIdentity;
import com.spark.user.auth.google.GoogleIdTokenVerifier;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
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
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.nullValue;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@Tag("local-mysql")
class GoogleSocialLocalMysqlTest {

    private static final String SERVICE = "a1000001-0000-4000-8000-000000000001";
    private static final String PRIVACY = "a1000001-0000-4000-8000-000000000002";
    private static final String PAYMENT = "a1000001-0000-4000-8000-000000000003";
    private static final String AGREEMENTS = """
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

    @MockitoBean
    private GoogleIdTokenVerifier googleIdTokenVerifier;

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
    void signupThenLoginKeepsOneSocialRowAndNoPassword() throws Exception {
        String email = email();
        String subject = "google-" + UUID.randomUUID();
        when(googleIdTokenVerifier.verify("good-token")).thenReturn(new GoogleIdentity(subject, email));

        mockMvc.perform(post("/api/v1/auth/social/login")
                        .contentType("application/json")
                        .content(loginJson()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4106))
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.emailInputRequired").value(false))
                .andExpect(jsonPath("$.emailVerificationRequired").value(false))
                .andExpect(header().doesNotExist("Authorization"));

        MvcResult created = mockMvc.perform(post("/api/v1/auth/social/signup")
                        .contentType("application/json")
                        .content(trustedSignupJson(email)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.nickname").isNotEmpty())
                .andExpect(header().doesNotExist("Authorization"))
                .andReturn();
        String userId = com.jayway.jsonpath.JsonPath.read(created.getResponse().getContentAsString(), "$.userId");

        mockMvc.perform(post("/api/v1/auth/social/login")
                        .contentType("application/json")
                        .content(loginJson()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.userId").value(userId))
                .andExpect(header().string("Authorization", startsWith("Bearer ")));

        assertThat(count("SELECT COUNT(*) FROM member_social_account WHERE provider = 'GOOGLE' AND provider_user_id = ?", subject))
                .isEqualTo(1L);
        assertThat(count("SELECT COUNT(*) FROM member_credential WHERE member_uuid = ?", userId)).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT member_uuid FROM member WHERE email = ?",
                String.class,
                email)).isEqualTo(userId);

        mockMvc.perform(post("/api/v1/auth/social/signup")
                        .contentType("application/json")
                        .content(trustedSignupJson(email)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(4017));
        assertThat(count("SELECT COUNT(*) FROM member WHERE email = ?", email)).isEqualTo(1L);
    }

    @Test
    void rejectsBadTokenDuplicateEmailMismatchAndMemberStatus() throws Exception {
        when(googleIdTokenVerifier.verify("bad-token"))
                .thenThrow(new BusinessException(ErrorCode.INVALID_GOOGLE_ID_TOKEN));
        mockMvc.perform(post("/api/v1/auth/social/login")
                        .contentType("application/json")
                        .content("""
                                {"provider":"GOOGLE","idToken":"bad-token"}
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4107))
                .andExpect(header().doesNotExist("Authorization"));

        String existing = email();
        jdbcTemplate.update("""
                INSERT INTO member (member_uuid, email, nickname, preferred_language, status)
                VALUES (?, ?, ?, 'ko', 'ACTIVE')
                """, UUID.randomUUID().toString(), existing, "nick" + existing.substring(0, 8));
        String subject = "google-" + UUID.randomUUID();
        when(googleIdTokenVerifier.verify("good-token")).thenReturn(new GoogleIdentity(subject, existing));
        String socialToken = confirm(existing, "SOCIAL_SIGNUP");
        mockMvc.perform(post("/api/v1/auth/social/signup")
                        .contentType("application/json")
                        .content(signupJson(existing, socialToken)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(4009));
        assertThat(count(
                "SELECT COUNT(*) FROM member_social_account WHERE provider_user_id = ?",
                subject)).isZero();

        String googleEmail = email();
        String otherEmail = email();
        when(googleIdTokenVerifier.verify("good-token")).thenReturn(new GoogleIdentity(subject, googleEmail));
        String otherToken = confirm(otherEmail, "SOCIAL_SIGNUP");
        mockMvc.perform(post("/api/v1/auth/social/signup")
                        .contentType("application/json")
                        .content(signupJson(otherEmail, otherToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4016));

        String signupEmail = email();
        String signupSubject = "google-" + UUID.randomUUID();
        when(googleIdTokenVerifier.verify("good-token")).thenReturn(new GoogleIdentity(signupSubject, signupEmail));
        MvcResult created = mockMvc.perform(post("/api/v1/auth/social/signup")
                        .contentType("application/json")
                        .content(signupJson(signupEmail, confirm(signupEmail, "SOCIAL_SIGNUP"))))
                .andExpect(status().isCreated())
                .andReturn();
        String userId = com.jayway.jsonpath.JsonPath.read(created.getResponse().getContentAsString(), "$.userId");
        jdbcTemplate.update("UPDATE member SET status = 'SUSPENDED' WHERE member_uuid = ?", userId);
        mockMvc.perform(post("/api/v1/auth/social/login").contentType("application/json").content(loginJson()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4101))
                .andExpect(header().doesNotExist("Authorization"));
        jdbcTemplate.update(
                "UPDATE member SET status = 'WITHDRAWN', withdrawn_at = CURRENT_TIMESTAMP(6) WHERE member_uuid = ?",
                userId);
        mockMvc.perform(post("/api/v1/auth/social/login").contentType("application/json").content(loginJson()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4102))
                .andExpect(header().doesNotExist("Authorization"));
    }

    @Test
    void signupProofsAreNotInterchangeableAndTypedEmailIsStored() throws Exception {
        String email = email();
        String signupToken = confirm(email, "SIGNUP");
        when(googleIdTokenVerifier.verify("good-token")).thenReturn(new GoogleIdentity("google-typed", null));
        mockMvc.perform(post("/api/v1/auth/social/signup")
                        .contentType("application/json")
                        .content(signupJson(email, signupToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));

        String socialToken = confirm(email, "SOCIAL_SIGNUP");
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","verificationToken":"%s","password":"Password123!","preferredLanguage":"ko","agreements":%s}
                                """.formatted(email, socialToken, AGREEMENTS)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));

        mockMvc.perform(post("/api/v1/auth/social/login").contentType("application/json").content(loginJson()))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4106))
                .andExpect(jsonPath("$.email").value(nullValue()))
                .andExpect(jsonPath("$.emailInputRequired").value(true))
                .andExpect(jsonPath("$.emailVerificationRequired").value(true));

        mockMvc.perform(post("/api/v1/auth/social/signup")
                        .contentType("application/json")
                        .content(signupJson(email, socialToken)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email));
        assertThat(count("SELECT COUNT(*) FROM member_credential mc JOIN member m ON m.member_uuid = mc.member_uuid WHERE m.email = ?", email))
                .isZero();
    }

    @Test
    void concurrentSignupCreatesOneMember() throws Exception {
        String first = email();
        String second = email();
        String subject = "google-race-" + UUID.randomUUID();
        when(googleIdTokenVerifier.verify("good-token")).thenReturn(new GoogleIdentity(subject, null));
        String firstToken = confirm(first, "SOCIAL_SIGNUP");
        String secondToken = confirm(second, "SOCIAL_SIGNUP");
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<Integer> firstStatus = executor.submit(() -> signupStatus(first, firstToken, start));
            Future<Integer> secondStatus = executor.submit(() -> signupStatus(second, secondToken, start));
            start.countDown();
            List<Integer> statuses = List.of(firstStatus.get(), secondStatus.get());
            assertThat(statuses).contains(201);
            assertThat(statuses).contains(409);
        } finally {
            executor.shutdownNow();
        }
        assertThat(count(
                "SELECT COUNT(*) FROM member_social_account WHERE provider = 'GOOGLE' AND provider_user_id = ?",
                subject)).isEqualTo(1L);
        assertThat(count("SELECT COUNT(*) FROM member WHERE email IN (?, ?)", first, second)).isEqualTo(1L);
    }

    private int signupStatus(String email, String token, CountDownLatch start) throws Exception {
        start.await();
        MvcResult result = mockMvc.perform(post("/api/v1/auth/social/signup")
                        .contentType("application/json")
                        .content(signupJson(email, token)))
                .andReturn();
        return result.getResponse().getStatus();
    }

    private String confirm(String email, String purpose) throws Exception {
        mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","purpose":"%s"}
                                """.formatted(email, purpose)))
                .andExpect(status().isCreated());
        MvcResult confirmed = mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","purpose":"%s","verificationCode":"%s"}
                                """.formatted(email, purpose, sentCode.get())))
                .andExpect(status().isOk())
                .andReturn();
        return com.jayway.jsonpath.JsonPath.read(confirmed.getResponse().getContentAsString(), "$.verificationToken");
    }

    private static String loginJson() {
        return """
                {"provider":"GOOGLE","idToken":"good-token"}
                """;
    }

    private static String trustedSignupJson(String email) {
        return """
                {"provider":"GOOGLE","idToken":"good-token","email":"%s","preferredLanguage":"ko","agreements":%s}
                """.formatted(email, AGREEMENTS);
    }

    private static String signupJson(String email, String token) {
        return """
                {"provider":"GOOGLE","idToken":"good-token","email":"%s","verificationToken":"%s","preferredLanguage":"ko","agreements":%s}
                """.formatted(email, token, AGREEMENTS);
    }

    private String email() {
        String email = "g" + UUID.randomUUID().toString().replace("-", "") + "@example.com";
        emails.add(email);
        return email;
    }

    private void deleteEmail(String email) {
        List<String> memberUuids = jdbcTemplate.queryForList(
                "SELECT member_uuid FROM member WHERE email = ?",
                String.class,
                email);
        for (String memberUuid : memberUuids) {
            jdbcTemplate.update("DELETE FROM member_social_account WHERE member_uuid = ?", memberUuid);
            jdbcTemplate.update("DELETE FROM member_terms_agreement WHERE member_uuid = ?", memberUuid);
            jdbcTemplate.update("DELETE FROM member_credential WHERE member_uuid = ?", memberUuid);
        }
        jdbcTemplate.update("DELETE FROM member WHERE email = ?", email);
        jdbcTemplate.update("DELETE FROM email_challenge WHERE email = ?", email);
        jdbcTemplate.update("DELETE FROM email_verification_limit WHERE email = ?", email);
    }

    private long count(String sql, Object... args) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class, args);
        return value == null ? 0L : value;
    }
}
