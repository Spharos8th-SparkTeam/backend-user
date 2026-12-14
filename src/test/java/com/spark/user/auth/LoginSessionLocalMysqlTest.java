package com.spark.user.auth;

import jakarta.servlet.ServletException;
import com.jayway.jsonpath.JsonPath;
import com.spark.user.auth.google.GoogleIdTokenVerifier;
import com.spark.user.auth.google.GoogleIdentity;
import com.spark.user.auth.service.LoginSessionStore;
import com.spark.user.common.crypto.OneWayHasher;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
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
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.startsWith;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@Tag("login-session-mysql")
@EnabledIfEnvironmentVariable(named = "LOGIN_SESSION_TEST_URL", matches = ".+")
class LoginSessionLocalMysqlTest {

    private static final String SERVICE = "a1000001-0000-4000-8000-000000000001";
    private static final String PRIVACY = "a1000001-0000-4000-8000-000000000002";
    private static final String PAYMENT = "a1000001-0000-4000-8000-000000000003";
    private static final String PASSWORD = "Password123!";
    private static final String CHANGED_PASSWORD = "ChangedPassword1!";
    private static final String REQUIRED_AGREEMENTS = """
            [
              {"termsId":"%s","agreed":true},
              {"termsId":"%s","agreed":true},
              {"termsId":"%s","agreed":true}
            ]
            """.formatted(SERVICE, PRIVACY, PAYMENT);

    @DynamicPropertySource
    static void isolatedDatabase(DynamicPropertyRegistry registry) {
        LoginJwtTestSupport.registerConnected(registry);
        registry.add("spring.datasource.url", () -> requiredEnv("LOGIN_SESSION_TEST_URL"));
        registry.add("spring.datasource.username", () -> requiredEnv("LOGIN_SESSION_TEST_USERNAME"));
        registry.add("spring.datasource.password", () -> requiredEnv("LOGIN_SESSION_TEST_PASSWORD"));
        registry.add("eureka.client.enabled", () -> "false");
    }

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @Autowired
    private LoginSessionStore loginSessionStore;

    @MockitoBean
    private EmailSender emailSender;

    @MockitoBean
    private GoogleIdTokenVerifier googleIdTokenVerifier;

    @MockitoSpyBean
    private OneWayHasher oneWayHasher;

    @MockitoSpyBean
    private LoginAccessToken loginAccessToken;

    private final AtomicReference<String> sentCode = new AtomicReference<>();
    private final List<String> emails = new ArrayList<>();
    private final AtomicReference<CountDownLatch> releaseLoginMatch = new AtomicReference<>();
    private final AtomicReference<CountDownLatch> loginMatchEntered = new AtomicReference<>();
    private final AtomicBoolean failNextAccessToken = new AtomicBoolean();

    @BeforeEach
    void captureSentCode() {
        sentCode.set(null);
        lenient().doAnswer(invocation -> {
            sentCode.set(invocation.getArgument(3));
            return null;
        }).when(emailSender).sendVerificationCode(any(), any(), any(), any());
        lenient().doAnswer(invocation -> {
            if (PASSWORD.equals(invocation.getArgument(0))) {
                CountDownLatch release = releaseLoginMatch.getAndSet(null);
                if (release != null) {
                    loginMatchEntered.get().countDown();
                    assertThat(release.await(15, TimeUnit.SECONDS)).isTrue();
                }
            }
            return invocation.callRealMethod();
        }).when(oneWayHasher).matches(any(), any());
        lenient().doAnswer(invocation -> {
            if (failNextAccessToken.compareAndSet(true, false)) {
                throw new IllegalStateException("로그인 토큰 발급이 연결되지 않았습니다.");
            }
            return invocation.callRealMethod();
        }).when(loginAccessToken).issue(any());
    }

    @AfterEach
    void deleteFixtures() {
        releaseLoginMatch.set(null);
        failNextAccessToken.set(false);
        for (String email : emails) {
            deleteEmail(email);
        }
    }

    @Test
    void emailLoginKeepsProfileAndStoresOnlyHash() throws Exception {
        String email = signUp();
        MvcResult login = login(email, PASSWORD);
        String refreshToken = refreshHeader(login);
        String body = login.getResponse().getContentAsString();
        String memberUuid = JsonPath.read(body, "$.userId");

        assertThat(body.contains(refreshToken)).isFalse();
        assertThat(login.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
        String stored = currentHash(memberUuid);
        assertThat(stored).hasSize(64);
        assertThat(stored.equals(refreshToken)).isFalse();
        assertThat(stored.equals(RefreshTokenValues.hash(refreshToken))).isTrue();
    }

    @Test
    void refreshRotatesWithoutExtendingAbsoluteExpiry() throws Exception {
        String email = signUp();
        MvcResult login = login(email, PASSWORD);
        String memberUuid = JsonPath.read(login.getResponse().getContentAsString(), "$.userId");
        String before = absoluteExpiry(memberUuid);
        String first = refreshHeader(login);

        MvcResult refreshed = refresh(first, expiredAuthorization(memberUuid));
        String second = refreshHeader(refreshed);

        assertThat(second.equals(first)).isFalse();
        assertThat(absoluteExpiry(memberUuid)).isEqualTo(before);
        assertThat(refreshed.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
        assertThat(refreshed.getResponse().getContentAsString().contains(second)).isFalse();
        mockMvc.perform(post("/api/v1/auth/refresh").header(RefreshTokenHeader.NAME, first))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4105));
        assertThat(revokedCount(memberUuid)).isEqualTo(1);
        mockMvc.perform(post("/api/v1/auth/refresh").header(RefreshTokenHeader.NAME, second))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4105));
        assertThat(revokedCount(memberUuid)).isEqualTo(1);
    }

    @Test
    void expiredSessionRejectsWithoutRevoke() throws Exception {
        String email = signUp();
        MvcResult login = login(email, PASSWORD);
        String memberUuid = JsonPath.read(login.getResponse().getContentAsString(), "$.userId");
        String refreshToken = refreshHeader(login);
        jdbcTemplate.update(
                "UPDATE member_login_session SET absolute_expires_at = '2000-01-01 00:00:00.000000' "
                        + "WHERE member_uuid = ?",
                memberUuid);

        mockMvc.perform(post("/api/v1/auth/refresh").header(RefreshTokenHeader.NAME, refreshToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4104));
        assertThat(revokedCount(memberUuid)).isZero();
    }

    @Test
    void suspendedMemberRejectsUntilActiveAgain() throws Exception {
        String email = signUp();
        MvcResult login = login(email, PASSWORD);
        String memberUuid = JsonPath.read(login.getResponse().getContentAsString(), "$.userId");
        String refreshToken = refreshHeader(login);
        jdbcTemplate.update("UPDATE member SET status = 'SUSPENDED' WHERE member_uuid = ?", memberUuid);

        mockMvc.perform(post("/api/v1/auth/refresh").header(RefreshTokenHeader.NAME, refreshToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4101));
        assertThat(revokedCount(memberUuid)).isZero();

        jdbcTemplate.update("UPDATE member SET status = 'ACTIVE' WHERE member_uuid = ?", memberUuid);
        mockMvc.perform(post("/api/v1/auth/refresh").header(RefreshTokenHeader.NAME, refreshToken))
                .andExpect(status().isOk());
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void concurrentRefreshAllowsOneSuccessThenRevokesSession() throws Exception {
        String email = signUp();
        MvcResult login = login(email, PASSWORD);
        String memberUuid = JsonPath.read(login.getResponse().getContentAsString(), "$.userId");
        String refreshToken = refreshHeader(login);
        List<MvcResult> results = race(() -> refreshResult(refreshToken));

        long successes = results.stream().filter(result -> result.getResponse().getStatus() == 200).count();
        assertThat(successes).isLessThanOrEqualTo(1);
        assertThat(revokedCount(memberUuid)).isEqualTo(1);
        for (MvcResult result : results) {
            if (result.getResponse().getStatus() == 200) {
                mockMvc.perform(post("/api/v1/auth/refresh")
                                .header(RefreshTokenHeader.NAME, refreshHeader(result)))
                        .andExpect(status().isUnauthorized());
            }
        }
        mockMvc.perform(post("/api/v1/auth/refresh").header(RefreshTokenHeader.NAME, refreshToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void refreshAndLogoutLeaveSessionRevoked() throws Exception {
        String email = signUp();
        MvcResult login = login(email, PASSWORD);
        String memberUuid = JsonPath.read(login.getResponse().getContentAsString(), "$.userId");
        String refreshToken = refreshHeader(login);
        List<MvcResult> results = race(
                () -> refreshResult(refreshToken),
                () -> logoutResult(refreshToken));

        assertThat(revokedCount(memberUuid)).isEqualTo(1);
        mockMvc.perform(post("/api/v1/auth/refresh").header(RefreshTokenHeader.NAME, refreshToken))
                .andExpect(status().isUnauthorized());
        for (MvcResult result : results) {
            if (result.getResponse().getStatus() == 200) {
                mockMvc.perform(post("/api/v1/auth/refresh")
                                .header(RefreshTokenHeader.NAME, refreshHeader(result)))
                        .andExpect(status().isUnauthorized());
            }
        }
    }

    @Test
    void repeatedLogoutKeepsOtherDevice() throws Exception {
        String email = signUp();
        MvcResult first = login(email, PASSWORD);
        MvcResult second = login(email, PASSWORD);
        String memberUuid = JsonPath.read(first.getResponse().getContentAsString(), "$.userId");
        String current = refreshHeader(first);
        String other = refreshHeader(second);

        mockMvc.perform(post("/api/v1/auth/logout").header(RefreshTokenHeader.NAME, current))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/api/v1/auth/logout").header(RefreshTokenHeader.NAME, current))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/api/v1/auth/refresh").header(RefreshTokenHeader.NAME, current))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/refresh").header(RefreshTokenHeader.NAME, other))
                .andExpect(status().isOk());
        assertThat(revokedCount(memberUuid)).isEqualTo(1);
    }

    @Test
    void failedPasswordChangeAndWithdrawKeepSessions() throws Exception {
        String email = signUp();
        MvcResult login = login(email, PASSWORD);
        String memberUuid = JsonPath.read(login.getResponse().getContentAsString(), "$.userId");
        String refreshToken = refreshHeader(login);
        String authorization = login.getResponse().getHeader("Authorization");
        String changeToken = verificationToken(email, "PASSWORD_CHANGE");

        mockMvc.perform(patch("/api/v1/auth/password")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content("""
                                {"currentPassword":"wrong-password","password":"%s","verificationToken":"%s"}
                                """.formatted(CHANGED_PASSWORD, changeToken)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4100));
        String kept = refreshHeader(mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(RefreshTokenHeader.NAME, refreshToken))
                .andExpect(status().isOk())
                .andReturn());

        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            loginSessionStore.revokeAll(UUID.fromString(memberUuid));
            throw new BusinessException(ErrorCode.INVALID_EMAIL_OR_PASSWORD);
        })).isInstanceOf(BusinessException.class);
        String afterRollback = refreshHeader(mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(RefreshTokenHeader.NAME, kept))
                .andExpect(status().isOk())
                .andReturn());

        String withdrawToken = verificationToken(email, "WITHDRAW");
        mockMvc.perform(delete("/api/v1/users/" + memberUuid)
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content("""
                                {"currentPassword":"wrong-password","verificationToken":"%s"}
                                """.formatted(withdrawToken)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/refresh").header(RefreshTokenHeader.NAME, afterRollback))
                .andExpect(status().isOk());
    }

    @Test
    void passwordResetChangeAndWithdrawRevokeSessionsButAccessTokenStaysUntilExpiry() throws Exception {
        String email = signUp();
        MvcResult first = login(email, PASSWORD);
        MvcResult second = login(email, PASSWORD);
        String memberUuid = JsonPath.read(first.getResponse().getContentAsString(), "$.userId");
        String authorization = first.getResponse().getHeader("Authorization");
        String firstRefresh = refreshHeader(first);
        String secondRefresh = refreshHeader(second);
        String changeToken = verificationToken(email, "PASSWORD_CHANGE");

        mockMvc.perform(patch("/api/v1/auth/password")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content("""
                                {"currentPassword":"%s","password":"%s","verificationToken":"%s"}
                                """.formatted(PASSWORD, CHANGED_PASSWORD, changeToken)))
                .andExpect(status().isNoContent());
        mockMvc.perform(get("/api/v1/users/" + memberUuid).header("Authorization", authorization))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/v1/auth/refresh").header(RefreshTokenHeader.NAME, firstRefresh))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/v1/auth/refresh").header(RefreshTokenHeader.NAME, secondRefresh))
                .andExpect(status().isUnauthorized());

        MvcResult relogin = login(email, CHANGED_PASSWORD);
        String resetRefresh = refreshHeader(relogin);
        String resetToken = verificationToken(email, "PASSWORD_RESET");
        mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","verificationToken":"%s","password":"%s"}
                                """.formatted(email, resetToken, PASSWORD)))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/api/v1/auth/refresh").header(RefreshTokenHeader.NAME, resetRefresh))
                .andExpect(status().isUnauthorized());

        MvcResult afterReset = login(email, PASSWORD);
        String withdrawRefresh = refreshHeader(afterReset);
        String withdrawAuthorization = afterReset.getResponse().getHeader("Authorization");
        String withdrawToken = verificationToken(email, "WITHDRAW");
        mockMvc.perform(delete("/api/v1/users/" + memberUuid)
                        .header("Authorization", withdrawAuthorization)
                        .contentType("application/json")
                        .content("""
                                {"currentPassword":"%s","verificationToken":"%s"}
                                """.formatted(PASSWORD, withdrawToken)))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/api/v1/auth/refresh").header(RefreshTokenHeader.NAME, withdrawRefresh))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/users/" + memberUuid).header("Authorization", withdrawAuthorization))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4102));
    }

    @Test
    void googleLoginUsesSameRefreshHeaderWithoutLiveOauth() throws Exception {
        String email = signUp();
        String memberUuid = jdbcTemplate.queryForObject(
                "SELECT member_uuid FROM member WHERE email = ?",
                String.class,
                email);
        jdbcTemplate.update(
                "INSERT INTO member_social_account (member_uuid, provider, provider_user_id) VALUES (?, 'GOOGLE', ?)",
                memberUuid,
                "google-subject");
        when(googleIdTokenVerifier.verify("google-test-id"))
                .thenReturn(new GoogleIdentity("google-subject", email, true));

        MvcResult login = mockMvc.perform(post("/api/v1/auth/social/login")
                        .contentType("application/json")
                        .content("""
                                {"provider":"GOOGLE","idToken":"google-test-id"}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string("Authorization", startsWith("Bearer ")))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.userId").value(memberUuid))
                .andReturn();
        String refreshToken = refreshHeader(login);
        assertThat(login.getResponse().getContentAsString().contains(refreshToken)).isFalse();
        mockMvc.perform(post("/api/v1/auth/refresh").header(RefreshTokenHeader.NAME, refreshToken))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"));
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void passwordChangeDuringBcryptDoesNotKeepSessionFromOldCredential() throws Exception {
        String email = signUp();
        MvcResult first = login(email, PASSWORD);
        String memberUuid = JsonPath.read(first.getResponse().getContentAsString(), "$.userId");
        String firstRefresh = refreshHeader(first);
        String authorization = first.getResponse().getHeader("Authorization");
        String changeToken = verificationToken(email, "PASSWORD_CHANGE");
        MvcResult overlapping = loginWhilePasswordChanges(email, () -> mockMvc.perform(patch("/api/v1/auth/password")
                        .header("Authorization", authorization)
                        .contentType("application/json")
                        .content("""
                                {"currentPassword":"%s","password":"%s","verificationToken":"%s"}
                                """.formatted(PASSWORD, CHANGED_PASSWORD, changeToken)))
                .andExpect(status().isNoContent())
                .andReturn());

        assertThat(overlapping.getResponse().getStatus()).isEqualTo(401);
        assertThat((Integer) JsonPath.read(overlapping.getResponse().getContentAsString(), "$.code"))
                .isEqualTo(4100);
        assertThat(openSessionCount(memberUuid)).isZero();
        mockMvc.perform(post("/api/v1/auth/refresh").header(RefreshTokenHeader.NAME, firstRefresh))
                .andExpect(status().isUnauthorized());
        login(email, CHANGED_PASSWORD);
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void passwordResetDuringBcryptDoesNotKeepSessionFromOldCredential() throws Exception {
        String email = signUp();
        String resetToken = verificationToken(email, "PASSWORD_RESET");
        MvcResult overlapping = loginWhilePasswordChanges(email, () -> mockMvc.perform(post("/api/v1/auth/password/reset")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","verificationToken":"%s","password":"%s"}
                                """.formatted(email, resetToken, CHANGED_PASSWORD)))
                .andExpect(status().isNoContent())
                .andReturn());

        assertThat(overlapping.getResponse().getStatus()).isEqualTo(401);
        assertThat((Integer) JsonPath.read(overlapping.getResponse().getContentAsString(), "$.code"))
                .isEqualTo(4100);
        String memberUuid = jdbcTemplate.queryForObject(
                "SELECT member_uuid FROM member WHERE email = ?",
                String.class,
                email);
        assertThat(openSessionCount(memberUuid)).isZero();
        mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, PASSWORD)))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4100));
        login(email, CHANGED_PASSWORD);
    }

    @Test
    void failedAccessTokenIssueKeepsPreviousRefreshToken() throws Exception {
        String email = signUp();
        MvcResult login = login(email, PASSWORD);
        String memberUuid = JsonPath.read(login.getResponse().getContentAsString(), "$.userId");
        String refreshToken = refreshHeader(login);
        failNextAccessToken.set(true);

        assertThatThrownBy(() -> mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(RefreshTokenHeader.NAME, refreshToken))
                .andReturn())
                .isInstanceOf(ServletException.class);
        assertThat(openTokenCount(memberUuid)).isEqualTo(1);

        MvcResult refreshed = mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(RefreshTokenHeader.NAME, refreshToken))
                .andExpect(status().isOk())
                .andExpect(header().string("Authorization", startsWith("Bearer ")))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andReturn();
        String next = refreshHeader(refreshed);
        assertThat(next.equals(refreshToken)).isFalse();
        mockMvc.perform(post("/api/v1/auth/refresh").header(RefreshTokenHeader.NAME, refreshToken))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(4105));
        assertThat(revokedCount(memberUuid)).isEqualTo(1);
    }

    private MvcResult loginWhilePasswordChanges(String email, RaceCall passwordChange) throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        loginMatchEntered.set(entered);
        releaseLoginMatch.set(release);
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<MvcResult> overlapping = pool.submit(() -> mockMvc.perform(post("/api/v1/auth/login")
                            .contentType("application/json")
                            .content("""
                                    {"email":"%s","password":"%s"}
                                    """.formatted(email, PASSWORD)))
                    .andReturn());
            assertThat(entered.await(15, TimeUnit.SECONDS)).isTrue();
            passwordChange.call();
            release.countDown();
            return overlapping.get(15, TimeUnit.SECONDS);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    private MvcResult login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/login")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","password":"%s"}
                                """.formatted(email, password)))
                .andExpect(status().isOk())
                .andExpect(header().string("Authorization", startsWith("Bearer ")))
                .andExpect(jsonPath("$.email").value(email))
                .andReturn();
    }

    private MvcResult refresh(String refreshToken, String authorization) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/refresh")
                        .header("Authorization", authorization)
                        .header(RefreshTokenHeader.NAME, refreshToken))
                .andExpect(status().isOk())
                .andExpect(header().string("Authorization", startsWith("Bearer ")))
                .andReturn();
    }

    private MvcResult refreshResult(String refreshToken) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/refresh")
                        .header(RefreshTokenHeader.NAME, refreshToken))
                .andReturn();
    }

    private MvcResult logoutResult(String refreshToken) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/logout")
                        .header(RefreshTokenHeader.NAME, refreshToken))
                .andReturn();
    }

    private String expiredAuthorization(String memberUuid) {
        return "Bearer " + LoginJwtTestSupport.expiredToken(UUID.fromString(memberUuid));
    }

    private List<MvcResult> race(RaceCall first, RaceCall second) throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<MvcResult> left = pool.submit(() -> {
                start.await();
                return first.call();
            });
            Future<MvcResult> right = pool.submit(() -> {
                start.await();
                return second.call();
            });
            start.countDown();
            return List.of(left.get(20, TimeUnit.SECONDS), right.get(20, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }
    }

    private List<MvcResult> race(RaceCall call) throws Exception {
        return race(call, call);
    }

    private String signUp() throws Exception {
        String email = "refresh-it-" + UUID.randomUUID() + "@example.com";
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

    private String currentHash(String memberUuid) {
        return jdbcTemplate.queryForObject(
                """
                SELECT token.token_hash
                FROM member_login_session_token token
                JOIN member_login_session session ON session.session_uuid = token.session_uuid
                WHERE session.member_uuid = ? AND token.consumed_at IS NULL
                """,
                String.class,
                memberUuid);
    }

    private String absoluteExpiry(String memberUuid) {
        return jdbcTemplate.queryForObject(
                """
                SELECT CAST(absolute_expires_at AS CHAR)
                FROM member_login_session
                WHERE member_uuid = ? AND revoked_at IS NULL
                """,
                String.class,
                memberUuid);
    }

    private int openSessionCount(String memberUuid) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM member_login_session WHERE member_uuid = ? AND revoked_at IS NULL",
                Integer.class,
                memberUuid);
        return count == null ? 0 : count;
    }

    private int openTokenCount(String memberUuid) {
        Integer count = jdbcTemplate.queryForObject(
                """
                SELECT COUNT(*)
                FROM member_login_session_token token
                JOIN member_login_session session ON session.session_uuid = token.session_uuid
                WHERE session.member_uuid = ?
                  AND session.revoked_at IS NULL
                  AND token.consumed_at IS NULL
                """,
                Integer.class,
                memberUuid);
        return count == null ? 0 : count;
    }

    private int revokedCount(String memberUuid) {
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM member_login_session WHERE member_uuid = ? AND revoked_at IS NOT NULL",
                Integer.class,
                memberUuid);
        return count == null ? 0 : count;
    }

    private void deleteEmail(String email) {
        List<String> memberUuids = jdbcTemplate.queryForList(
                "SELECT member_uuid FROM member WHERE email = ?",
                String.class,
                email);
        for (String memberUuid : memberUuids) {
            List<String> sessions = jdbcTemplate.queryForList(
                    "SELECT session_uuid FROM member_login_session WHERE member_uuid = ?",
                    String.class,
                    memberUuid);
            for (String sessionUuid : sessions) {
                jdbcTemplate.update(
                        "DELETE FROM member_login_session_token WHERE session_uuid = ?",
                        sessionUuid);
            }
            jdbcTemplate.update("DELETE FROM member_login_session WHERE member_uuid = ?", memberUuid);
            jdbcTemplate.update("DELETE FROM member_social_account WHERE member_uuid = ?", memberUuid);
            jdbcTemplate.update("DELETE FROM member_terms_agreement WHERE member_uuid = ?", memberUuid);
            jdbcTemplate.update("DELETE FROM member_credential WHERE member_uuid = ?", memberUuid);
        }
        jdbcTemplate.update("DELETE FROM member WHERE email = ?", email);
        jdbcTemplate.update("DELETE FROM email_challenge WHERE email = ?", email);
        jdbcTemplate.update("DELETE FROM email_verification_limit WHERE email = ?", email);
    }

    private static String refreshHeader(MvcResult result) {
        String value = result.getResponse().getHeader(RefreshTokenHeader.NAME);
        assertThat(value).isNotBlank();
        return value;
    }

    private static String requiredEnv(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(name + " 가 없습니다.");
        }
        return value;
    }

    @FunctionalInterface
    private interface RaceCall {
        MvcResult call() throws Exception;
    }
}
