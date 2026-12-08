package com.spark.user.auth;

import com.jayway.jsonpath.JsonPath;
import com.spark.user.auth.service.SignupNicknameGenerator;
import com.spark.user.common.crypto.OneWayHasher;
import com.spark.user.email.EmailSender;
import com.spark.user.email.EmailVerificationLimitProperties;
import com.spark.user.email.entity.EmailChallenge;
import com.spark.user.email.repository.EmailChallengeRepository;
import com.spark.user.terms.repository.MemberTermsAgreementRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("local")
@EnabledIfEnvironmentVariable(named = "DB_PASSWORD", matches = ".+")
@Tag("local-mysql")
class EmailSignupLocalMysqlTest {

    private static final String SERVICE = "a1000001-0000-4000-8000-000000000001";
    private static final String PRIVACY = "a1000001-0000-4000-8000-000000000002";
    private static final String PAYMENT = "a1000001-0000-4000-8000-000000000003";
    private static final String MARKETING = "a1000001-0000-4000-8000-000000000004";
    private static final String REQUIRED_AGREEMENTS = """
            [
              {"termsId":"%s","agreed":true},
              {"termsId":"%s","agreed":true},
              {"termsId":"%s","agreed":true}
            ]
            """.formatted(SERVICE, PRIVACY, PAYMENT);

    @Autowired
    private org.springframework.test.web.servlet.MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EmailChallengeRepository emailChallengeRepository;

    @Autowired
    private OneWayHasher oneWayHasher;

    @Autowired
    private EmailVerificationLimitProperties limitProperties;

    @MockitoBean
    private EmailSender emailSender;

    @MockitoSpyBean
    private MemberTermsAgreementRepository agreementRepository;

    @MockitoSpyBean
    private SignupNicknameGenerator nicknameGenerator;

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
        reset(agreementRepository, nicknameGenerator);
    }

    @Test
    void readsSeededTermsFromLocalMysql() throws Exception {
        mockMvc.perform(get("/api/v1/terms"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].termsId").value(SERVICE))
                .andExpect(jsonPath("$[0].termsCode").value("SERVICE"))
                .andExpect(jsonPath("$[0].versionLabel").value("2026-01"))
                .andExpect(jsonPath("$[0].required").value(true))
                .andExpect(jsonPath("$[0].contentUrl")
                        .value("https://cdn.respark.local/terms/service-2026-01.html"))
                .andExpect(jsonPath("$[1].termsCode").value("PRIVACY"))
                .andExpect(jsonPath("$[2].termsCode").value("PAYMENT"))
                .andExpect(jsonPath("$[3].termsCode").value("MARKETING"))
                .andExpect(jsonPath("$[3].required").value(false));
    }

    // 확인은 끝나 있어도 가입 요청에 증표가 없으면 거절하고 회원을 저장하지 않는다.
    @Test
    void rejectsConfirmedEmailWhenSignupRequestHasNoProof() throws Exception {
        String email = email();
        sendAndConfirm(email);

        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(email, REQUIRED_AGREEMENTS)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));

        assertThat(memberCount(email)).isZero();
    }

    @Test
    void signupStoresMemberCredentialAndAgreements() throws Exception {
        String email = email();
        String token = sendAndConfirm(email);

        String body = mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(email, REQUIRED_AGREEMENTS, token)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.nickname").isNotEmpty())
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.preferredLanguage").value("ko"))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andExpect(jsonPath("$.verificationToken").doesNotExist())
                .andExpect(content().string(not(containsString("Password123!"))))
                .andExpect(content().string(not(containsString(token))))
                .andExpect(jsonPath("$.emailVerifiedAt").isNotEmpty())
                .andReturn()
                .getResponse()
                .getContentAsString();

        String userId = jdbcTemplate.queryForObject(
                "SELECT member_uuid FROM member WHERE email = ?",
                String.class,
                email);
        String nickname = JsonPath.read(body, "$.nickname");
        String storedNickname = jdbcTemplate.queryForObject(
                "SELECT nickname FROM member WHERE email = ?",
                String.class,
                email);
        assertThat(storedNickname).isEqualTo(nickname);
        assertThat(nickname).hasSizeBetween(1, 30);
        assertThat(body).contains(userId);
        String passwordHash = jdbcTemplate.queryForObject(
                "SELECT password_hash FROM member_credential WHERE member_uuid = ?",
                String.class,
                userId);
        assertThat(oneWayHasher.matches("Password123!", passwordHash)).isTrue();
        assertThat(passwordHash).doesNotContain("Password123!");
        Long agreed = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM member_terms_agreement WHERE member_uuid = ? AND agreed = 1",
                Long.class,
                userId);
        assertThat(agreed).isEqualTo(3L);
        String linkedMember = jdbcTemplate.queryForObject(
                "SELECT member_uuid FROM email_challenge WHERE email = ? ORDER BY id DESC LIMIT 1",
                String.class,
                email);
        assertThat(linkedMember).isEqualTo(userId);
    }

    @Test
    void rejectsMissingRequiredTermsWithoutSaving() throws Exception {
        String email = email();
        String token = sendAndConfirm(email);
        String agreements = """
                [{"termsId":"%s","agreed":true}]
                """.formatted(MARKETING);

        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(email, agreements, token)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value(4001));

        assertThat(memberCount(email)).isZero();
    }

    @Test
    void rejectsUnverifiedExpiredAndUsedProofs() throws Exception {
        String unverified = email();
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(unverified, REQUIRED_AGREEMENTS)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        assertThat(memberCount(unverified)).isZero();

        String expiredEmail = email();
        String expiredToken = "expired-signup-token";
        EmailChallenge expired = EmailChallenge.issue(
                expiredEmail,
                "SIGNUP",
                oneWayHasher.hash(expiredToken),
                LocalDateTime.now().minusMinutes(1));
        expired.consume(LocalDateTime.now().minusMinutes(2));
        emailChallengeRepository.saveAndFlush(expired);
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(expiredEmail, REQUIRED_AGREEMENTS, expiredToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4005));
        assertThat(memberCount(expiredEmail)).isZero();

        String usedEmail = email();
        String usedToken = "used-signup-token";
        EmailChallenge used = EmailChallenge.issue(
                usedEmail,
                "SIGNUP",
                oneWayHasher.hash(usedToken),
                LocalDateTime.now().plusMinutes(10));
        used.consume(LocalDateTime.now().minusMinutes(1));
        used.attachToMember(UUID.randomUUID());
        emailChallengeRepository.saveAndFlush(used);
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(usedEmail, REQUIRED_AGREEMENTS, usedToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4006));
        assertThat(memberCount(usedEmail)).isZero();

        String reusedEmail = email();
        String reusedToken = sendAndConfirm(reusedEmail);
        signup(reusedEmail, reusedToken);
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(reusedEmail, REQUIRED_AGREEMENTS, reusedToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4006));
        assertThat(memberCount(reusedEmail)).isEqualTo(1L);
    }

    @Test
    void confirmRejectsExpiredAndUsedCodes() throws Exception {
        String expiredEmail = email();
        EmailChallenge expired = EmailChallenge.issue(
                expiredEmail,
                "SIGNUP",
                oneWayHasher.hash("123456"),
                LocalDateTime.now().minusMinutes(1));
        emailChallengeRepository.saveAndFlush(expired);
        // 확인은 발송 때 만든 제한 행이 있어야 만료를 본다.
        openSignupLimit(expiredEmail);
        mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content(confirmJson(expiredEmail, "123456")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4005));

        String usedEmail = email();
        EmailChallenge used = EmailChallenge.issue(
                usedEmail,
                "SIGNUP",
                oneWayHasher.hash("123456"),
                LocalDateTime.now().plusMinutes(10));
        used.consume(LocalDateTime.now().minusMinutes(1));
        emailChallengeRepository.saveAndFlush(used);
        openSignupLimit(usedEmail);
        mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content(confirmJson(usedEmail, "123456")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4006));
    }

    @Test
    void rejectsDuplicateEmailAndRetriesNicknameCollision() throws Exception {
        String email = email();
        signup(email, sendAndConfirm(email));

        clearInvocations(nicknameGenerator);
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(email, REQUIRED_AGREEMENTS, sendAndConfirm(email))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.status").value(409))
                .andExpect(jsonPath("$.code").value(4009));
        verify(nicknameGenerator, times(1)).next();
        assertThat(memberCount(email)).isEqualTo(1L);
        assertThat(consumedProofCount(email)).isEqualTo(1L);

        String occupiedEmail = email();
        String occupiedNickname = "collisionnick";
        jdbcTemplate.update(
                """
                INSERT INTO member (member_uuid, email, nickname, preferred_language, status)
                VALUES (?, ?, ?, 'ko', 'ACTIVE')
                """,
                UUID.randomUUID().toString(),
                occupiedEmail,
                occupiedNickname);
        String otherEmail = email();
        doReturn(occupiedNickname, "freenick1234").when(nicknameGenerator).next();
        clearInvocations(nicknameGenerator);

        String body = mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(otherEmail, REQUIRED_AGREEMENTS, sendAndConfirm(otherEmail))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nickname").value("freenick1234"))
                .andReturn()
                .getResponse()
                .getContentAsString();
        verify(nicknameGenerator, times(2)).next();
        String storedNickname = jdbcTemplate.queryForObject(
                "SELECT nickname FROM member WHERE email = ?",
                String.class,
                otherEmail);
        assertThat(storedNickname).isEqualTo(JsonPath.read(body, "$.nickname"));
        assertThat(memberCount(otherEmail)).isEqualTo(1L);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT nickname FROM member WHERE email = ?",
                String.class,
                occupiedEmail)).isEqualTo(occupiedNickname);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM member WHERE nickname = ?",
                Long.class,
                occupiedNickname)).isEqualTo(1L);
        assertThat(consumedProofCount(otherEmail)).isEqualTo(1L);
        String linkedMember = jdbcTemplate.queryForObject(
                """
                SELECT member_uuid
                FROM email_challenge
                WHERE email = ? AND member_uuid IS NOT NULL
                """,
                String.class,
                otherEmail);
        String savedMember = jdbcTemplate.queryForObject(
                "SELECT member_uuid FROM member WHERE email = ?",
                String.class,
                otherEmail);
        assertThat(linkedMember).isEqualTo(savedMember);
    }

    @Test
    void rollsBackMemberWhenAgreementSaveFails() throws Exception {
        String email = email();
        String token = sendAndConfirm(email);
        doThrow(new IllegalStateException("forced agreement failure"))
                .when(agreementRepository)
                .saveAndFlush(any());

        assertThatThrownBy(() -> mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(email, REQUIRED_AGREEMENTS, token))))
                .hasRootCauseInstanceOf(IllegalStateException.class);

        assertThat(memberCount(email)).isZero();
        assertThat(credentialCount(email)).isZero();
        String linkedMember = jdbcTemplate.queryForObject(
                "SELECT member_uuid FROM email_challenge WHERE email = ? ORDER BY id DESC LIMIT 1",
                String.class,
                email);
        assertThat(linkedMember).isNull();
        String storedHash = latestCodeHash(email);
        assertThat(oneWayHasher.matches(token, storedHash)).isTrue();

        reset(agreementRepository);
        signup(email, token);
        assertThat(memberCount(email)).isEqualTo(1L);
        String userId = jdbcTemplate.queryForObject(
                "SELECT member_uuid FROM member WHERE email = ?",
                String.class,
                email);
        String consumedMember = jdbcTemplate.queryForObject(
                "SELECT member_uuid FROM email_challenge WHERE email = ? ORDER BY id DESC LIMIT 1",
                String.class,
                email);
        assertThat(consumedMember).isEqualTo(userId);
    }

    @Test
    void doesNotKeepChallengeWhenMailDeliveryFails() throws Exception {
        String email = email();
        doThrow(new IllegalStateException("이메일 발송 설정이 없습니다."))
                .when(emailSender)
                .sendVerificationCode(any(), any(), any(), any());

        assertThatThrownBy(() -> mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content("""
                                {"email":"%s","purpose":"SIGNUP"}
                                """.formatted(email))))
                .hasRootCauseInstanceOf(IllegalStateException.class);

        assertThat(challengeCount(email)).isZero();
        assertThat(limitCount(email)).isZero();
    }

    @Test
    void rejectsVerificationCodeBeforeItIsConfirmed() throws Exception {
        String email = email();
        sendCode(email);

        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(email, REQUIRED_AGREEMENTS, sentCode.get())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        assertThat(memberCount(email)).isZero();

        String token = confirmCode(email);
        signup(email, token);
        assertThat(memberCount(email)).isEqualTo(1L);
    }

    @Test
    void rejectsTokenIssuedForAnotherEmail() throws Exception {
        String email = email();
        String otherEmail = email();
        String token = sendAndConfirm(email);
        String otherToken = sendAndConfirm(otherEmail);

        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(email, REQUIRED_AGREEMENTS, otherToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        assertThat(memberCount(email)).isZero();
        assertThat(memberCount(otherEmail)).isZero();

        signup(email, token);
        signup(otherEmail, otherToken);
        assertThat(memberCount(email)).isEqualTo(1L);
        assertThat(memberCount(otherEmail)).isEqualTo(1L);
    }

    @Test
    void rejectsPreviousTokenAfterResend() throws Exception {
        String email = email();
        String previousToken = sendAndConfirm(email);
        String latestToken = sendAndConfirm(email);

        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(email, REQUIRED_AGREEMENTS, previousToken)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        assertThat(memberCount(email)).isZero();

        signup(email, latestToken);
        assertThat(memberCount(email)).isEqualTo(1L);
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void onlyOneConcurrentSignupConsumesProof() throws Exception {
        String email = email();
        String token = sendAndConfirm(email);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<MvcResult> first = pool.submit(() -> postSignup(email, token));
            Future<MvcResult> second = pool.submit(() -> postSignup(email, token));
            MvcResult firstResult = first.get(20, TimeUnit.SECONDS);
            MvcResult secondResult = second.get(20, TimeUnit.SECONDS);
            List<Integer> statuses = List.of(
                    firstResult.getResponse().getStatus(),
                    secondResult.getResponse().getStatus());
            List<Integer> codes = new ArrayList<>();
            codes.add(errorCode(firstResult));
            codes.add(errorCode(secondResult));
            assertThat(statuses).containsExactlyInAnyOrder(201, 400);
            assertThat(codes).containsOnlyOnce(4006);
        } finally {
            pool.shutdownNow();
        }
        assertThat(memberCount(email)).isEqualTo(1L);
        assertThat(credentialCount(email)).isEqualTo(1L);
    }

    @Test
    void usesTemporarySignupLimitValues() {
        assertThat(limitProperties.getResendInterval()).isEqualTo(Duration.ofSeconds(60));
        assertThat(limitProperties.getSendLimitPerHour()).isEqualTo(5);
        assertThat(limitProperties.getMaxFailedAttempts()).isEqualTo(5);
        assertThat(limitProperties.getAttemptLockDuration()).isEqualTo(Duration.ofMinutes(15));
    }

    @Test
    void rejectsSignupResendInsideInterval() throws Exception {
        String email = email();
        sendCode(email);

        mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content(sendJson(email)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.code").value(9000))
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.message").value("이메일 인증번호 재발송 대기 시간이 지나지 않았습니다."));

        assertThat(challengeCount(email)).isEqualTo(1L);
    }

    @Test
    void rejectsSignupSendWhenHourlyLimitIsReached() throws Exception {
        String email = email();
        for (int send = 0; send < 5; send++) {
            sendCode(email);
        }
        ageChallengeIfPresent(email);

        mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content(sendJson(email)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.code").value(9001))
                .andExpect(jsonPath("$.message").value("이메일 인증번호 발송 횟수를 초과했습니다."));

        assertThat(challengeCount(email)).isEqualTo(5L);
    }

    @Test
    void keepsFailedAttemptAfterRejectionAndResend() throws Exception {
        String email = email();
        sendCode(email);
        confirmWrong(email, 400, 4007);
        assertThat(failureCount(email)).isEqualTo(1);
        assertThat(challengeCount(email)).isEqualTo(1L);

        mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content(sendJson(email)))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value(9000));
        assertThat(failureCount(email)).isEqualTo(1);

        sendCode(email);
        assertThat(failureCount(email)).isEqualTo(1);
        confirmWrong(email, 400, 4007);
        assertThat(failureCount(email)).isEqualTo(2);
        assertThat(latestConsumedAt(email)).isNull();
    }

    @Test
    void locksAttemptsThenAllowsSignupAfterRelease() throws Exception {
        String email = email();
        sendCode(email);
        for (int attempt = 1; attempt <= 4; attempt++) {
            confirmWrong(email, 400, 4007);
            assertThat(failureCount(email)).isEqualTo(attempt);
        }
        confirmWrong(email, 429, 9002);
        assertThat(failureCount(email)).isEqualTo(5);
        assertThat(lockedUntil(email)).isNotNull();

        mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content(confirmJson(email, sentCode.get())))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value(9002))
                .andExpect(jsonPath("$.message").value("이메일 인증 시도 횟수를 초과했습니다."))
                .andExpect(content().string(not(containsString(sentCode.get()))));
        assertThat(failureCount(email)).isEqualTo(5);
        assertThat(latestConsumedAt(email)).isNull();

        sendCode(email);
        assertThat(failureCount(email)).isEqualTo(5);
        mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content(confirmJson(email, sentCode.get())))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value(9002));
        assertThat(failureCount(email)).isEqualTo(5);

        jdbcTemplate.update(
                "UPDATE email_verification_limit SET locked_until = ? WHERE email = ? AND purpose = 'SIGNUP'",
                LocalDateTime.now().minusSeconds(5),
                email);
        String token = confirmCode(email);
        assertThat(failureCount(email)).isZero();
        signup(email, token);
        assertThat(memberCount(email)).isEqualTo(1L);
    }

    // 임시 유효 시간 10분은 잠금 15분보다 짧다. 잠금 해제 시점의 기존 번호는 만료이고, 새 번호 확인 뒤에 가입한다.
    @Test
    void expiredCodeAtLockReleaseRequiresNewCodeBeforeSignup() throws Exception {
        String email = email();
        sendCode(email);
        String originalCode = sentCode.get();
        LocalDateTime expiresAt = latestExpiresAt(email);
        long ttlSeconds = Duration.between(LocalDateTime.now(), expiresAt).getSeconds();
        assertThat(ttlSeconds).isBetween(9 * 60L, 10 * 60L + 5);

        for (int attempt = 1; attempt <= 4; attempt++) {
            confirmWrong(email, 400, 4007);
        }
        confirmWrong(email, 429, 9002);

        LocalDateTime lockedUntil = lockedUntil(email);
        long lockSeconds = Duration.between(LocalDateTime.now(), lockedUntil).getSeconds();
        assertThat(limitProperties.getAttemptLockDuration()).isEqualTo(Duration.ofMinutes(15));
        assertThat(lockSeconds).isBetween(14 * 60L, 15 * 60L + 30);
        assertThat(expiresAt).isBefore(lockedUntil);

        Duration expiredFor = Duration.between(expiresAt, lockedUntil);
        jdbcTemplate.update(
                """
                UPDATE email_challenge
                SET expires_at = ?, created_at = ?
                WHERE email = ? AND purpose = 'SIGNUP'
                """,
                LocalDateTime.now().minus(expiredFor),
                LocalDateTime.now().minus(limitProperties.getAttemptLockDuration()),
                email);
        jdbcTemplate.update(
                """
                UPDATE email_verification_limit
                SET locked_until = ?
                WHERE email = ? AND purpose = 'SIGNUP'
                """,
                LocalDateTime.now().minusSeconds(1),
                email);

        mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content(confirmJson(email, originalCode)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value(4005))
                .andExpect(jsonPath("$.message").value("이메일 인증이 만료되었습니다."))
                .andExpect(jsonPath("$.verificationToken").doesNotExist())
                .andExpect(content().string(not(containsString(originalCode))));
        assertThat(memberCount(email)).isZero();

        sendCode(email);
        String token = confirmCode(email);
        signup(email, token);
        assertThat(memberCount(email)).isEqualTo(1L);
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void concurrentSignupSendsKeepResendInterval() throws Exception {
        String email = email();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<MvcResult> first = pool.submit(() -> postSend(email));
            Future<MvcResult> second = pool.submit(() -> postSend(email));
            MvcResult firstResult = first.get(20, TimeUnit.SECONDS);
            MvcResult secondResult = second.get(20, TimeUnit.SECONDS);
            assertThat(List.of(
                    firstResult.getResponse().getStatus(),
                    secondResult.getResponse().getStatus()))
                    .containsExactlyInAnyOrder(201, 429);
            List<Integer> codes = new ArrayList<>();
            codes.add(errorCode(firstResult));
            codes.add(errorCode(secondResult));
            assertThat(codes).containsExactlyInAnyOrder(null, 9000);
        } finally {
            pool.shutdownNow();
        }
        assertThat(challengeCount(email)).isEqualTo(1L);
    }

    @Test
    @Timeout(value = 30, unit = TimeUnit.SECONDS)
    void concurrentSignupSendsDoNotExceedHourlyLimit() throws Exception {
        String email = email();
        for (int seed = 0; seed < 4; seed++) {
            seedAgedChallenge(email);
        }
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<MvcResult> first = pool.submit(() -> postSend(email));
            Future<MvcResult> second = pool.submit(() -> postSend(email));
            MvcResult firstResult = first.get(20, TimeUnit.SECONDS);
            MvcResult secondResult = second.get(20, TimeUnit.SECONDS);
            assertThat(List.of(
                    firstResult.getResponse().getStatus(),
                    secondResult.getResponse().getStatus()))
                    .containsExactlyInAnyOrder(201, 429);
            List<Integer> codes = new ArrayList<>();
            codes.add(errorCode(firstResult));
            codes.add(errorCode(secondResult));
            assertThat(codes).containsExactlyInAnyOrder(null, 9001);
        } finally {
            pool.shutdownNow();
        }
        assertThat(challengeCount(email)).isEqualTo(5L);
    }

    @Test
    void rejectsOversizedPasswordsWithoutSavingMember() throws Exception {
        String asciiEmail = email();
        String asciiPassword = "a".repeat(73);
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(asciiEmail, REQUIRED_AGREEMENTS, "unused-token", asciiPassword)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value(4011))
                .andExpect(jsonPath("$.message").value("비밀번호는 72바이트를 넘을 수 없습니다."))
                .andExpect(content().string(not(containsString(asciiPassword))));
        assertThat(memberCount(asciiEmail)).isZero();
        assertThat(credentialCount(asciiEmail)).isZero();

        String multibyteEmail = email();
        String multibytePassword = "가".repeat(25);
        assertThat(multibytePassword.getBytes(StandardCharsets.UTF_8)).hasSizeGreaterThan(72);
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(multibyteEmail,
                                REQUIRED_AGREEMENTS,
                                "unused-token",
                                multibytePassword)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.code").value(4011))
                .andExpect(content().string(not(containsString(multibytePassword))));
        assertThat(memberCount(multibyteEmail)).isZero();
        assertThat(credentialCount(multibyteEmail)).isZero();
    }

    @Test
    void rejectsSignupPasswordPolicyWithoutSavingMember() throws Exception {
        List<String> passwords = List.of(
                "Abcdef12!",
                "Abcdefghij1234567890A",
                "abcdefghij",
                "Abcdef123@",
                "Abcdef123 ",
                "Abcdef12가");
        for (String password : passwords) {
            String email = email();
            mockMvc.perform(post("/api/v1/auth/signup")
                            .contentType("application/json")
                            .content(signupJson(email, REQUIRED_AGREEMENTS, "unused-token", password)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.code").value(4013))
                    .andExpect(content().string(not(containsString(password))));
            assertThat(memberCount(email)).isZero();
            assertThat(credentialCount(email)).isZero();
        }

        String shortEmail = email();
        String token = sendAndConfirm(shortEmail);
        String shortPassword = "Abcdef123!";
        String body = mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(shortEmail, REQUIRED_AGREEMENTS, token, shortPassword)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.nickname").isNotEmpty())
                .andExpect(content().string(not(containsString(shortPassword))))
                .andReturn()
                .getResponse()
                .getContentAsString();
        String userId = jdbcTemplate.queryForObject(
                "SELECT member_uuid FROM member WHERE email = ?",
                String.class,
                shortEmail);
        String passwordHash = jdbcTemplate.queryForObject(
                "SELECT password_hash FROM member_credential WHERE member_uuid = ?",
                String.class,
                userId);
        assertThat(oneWayHasher.matches(shortPassword, passwordHash)).isTrue();
        String nickname = JsonPath.read(body, "$.nickname");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT nickname FROM member WHERE email = ?",
                String.class,
                shortEmail)).isEqualTo(nickname);
    }

    @Test
    void rejectsNullAgreementElementWithoutSavingMember() throws Exception {
        String email = email();
        String body = """
                {
                  "email": "%s",
                  "verificationToken": "unused-token",
                  "password": "Password123!",
                  "preferredLanguage": "ko",
                  "agreements": [null]
                }
                """.formatted(email);

        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(body))
                .andExpect(status().isBadRequest());

        assertThat(memberCount(email)).isZero();
        assertThat(credentialCount(email)).isZero();
    }

    @Test
    void rejectsDifferentCaseThanSentAddressWithoutTokenOrMember() throws Exception {
        String sent = "Signup-IT-" + UUID.randomUUID() + "@Example.com";
        emails.add(sent);
        String other = sent.toLowerCase(Locale.ROOT);
        assertThat(other).isNotEqualTo(sent);

        sendCode(sent);
        String storedChallenge = jdbcTemplate.queryForObject(
                "SELECT email FROM email_challenge WHERE email = ?",
                String.class,
                other);
        assertThat(storedChallenge).isEqualTo(sent);

        mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content(confirmJson(other, sentCode.get())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4008))
                .andExpect(jsonPath("$.verificationToken").doesNotExist());
        assertThat(latestConsumedAt(sent)).isNull();
        assertThat(failureCount(sent)).isZero();
        assertThat(oneWayHasher.matches(sentCode.get(), latestCodeHash(sent))).isTrue();

        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(other, REQUIRED_AGREEMENTS, "not-the-token")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        assertThat(exactMemberCount(sent)).isZero();
        assertThat(exactMemberCount(other)).isZero();
        assertThat(consumedProofCount(sent)).isZero();

        String token = confirmCode(sent);
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(other, REQUIRED_AGREEMENTS, token)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4004));
        assertThat(exactMemberCount(sent)).isZero();
        assertThat(exactMemberCount(other)).isZero();
        assertThat(consumedProofCount(sent)).isZero();
        assertThat(oneWayHasher.matches(token, latestCodeHash(sent))).isTrue();

        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(sent, REQUIRED_AGREEMENTS, token)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(sent));
        String storedMember = jdbcTemplate.queryForObject(
                "SELECT email FROM member WHERE BINARY email = ?",
                String.class,
                sent);
        assertThat(storedMember).isEqualTo(sent);
        assertThat(exactMemberCount(other)).isZero();
        assertThat(consumedProofCount(sent)).isEqualTo(1L);
    }

    @Test
    void blankVerificationCodeKeepsExistingProof() throws Exception {
        String email = email();
        String token = sendAndConfirm(email);
        long challenges = challengeCount(email);
        long limits = limitCount(email);
        clearInvocations(emailSender);

        for (String code : List.of("", "   ")) {
            mockMvc.perform(post("/api/v1/email/verifications")
                            .contentType("application/json")
                            .content(confirmJson(email, code)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.code").value(4007))
                    .andExpect(jsonPath("$.verificationToken").doesNotExist());
        }

        verify(emailSender, never()).sendVerificationCode(any(), any(), any(), any());
        assertThat(challengeCount(email)).isEqualTo(challenges);
        assertThat(limitCount(email)).isEqualTo(limits);
        assertThat(consumedProofCount(email)).isZero();
        assertThat(oneWayHasher.matches(token, latestCodeHash(email))).isTrue();
        signup(email, token);
        assertThat(memberCount(email)).isEqualTo(1L);
        assertThat(consumedProofCount(email)).isEqualTo(1L);
    }

    @Test
    void confirmWithoutSendDoesNotCreateLimitOrChallenge() throws Exception {
        String email = email();
        assertThat(challengeCount(email)).isZero();
        assertThat(limitCount(email)).isZero();
        clearInvocations(emailSender);

        mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content(confirmJson(email, "123456")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(4008));

        assertThat(challengeCount(email)).isZero();
        assertThat(limitCount(email)).isZero();
        verify(emailSender, never()).sendVerificationCode(any(), any(), any(), any());
    }

    @Test
    void passwordAndWithdrawPurposesReturnOneTimeToken() throws Exception {
        for (String purpose : List.of("PASSWORD_RESET", "PASSWORD_CHANGE", "WITHDRAW")) {
            String email = email();
            mockMvc.perform(post("/api/v1/email/verifications")
                            .contentType("application/json")
                            .content("""
                                    {"email":"%s","purpose":"%s"}
                                    """.formatted(email, purpose)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.verificationToken").doesNotExist());
            String code = sentCode.get();
            assertThat(code).hasSize(6);
            String wrongCode = "000000".equals(code) ? "000001" : "000000";
            mockMvc.perform(post("/api/v1/email/verifications")
                            .contentType("application/json")
                            .content("""
                                    {"email":"%s","purpose":"%s","verificationCode":"%s"}
                                    """.formatted(email, purpose, wrongCode)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(4007));
            String token = JsonPath.read(mockMvc.perform(post("/api/v1/email/verifications")
                            .contentType("application/json")
                            .content("""
                                    {"email":"%s","purpose":"%s","verificationCode":"%s"}
                                    """.formatted(email, purpose, code)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.purpose").value(purpose))
                    .andExpect(jsonPath("$.verificationToken").isNotEmpty())
                    .andReturn().getResponse().getContentAsString(), "$.verificationToken");
            assertThat(token).isNotEqualTo(code);
            verify(emailSender).sendVerificationCode(eq(email), eq(purpose), any(), eq(code));
        }
    }

    private static Integer errorCode(MvcResult result) throws Exception {
        if (result.getResponse().getStatus() == 201) {
            return null;
        }
        Number code = JsonPath.read(result.getResponse().getContentAsString(), "$.code");
        return code.intValue();
    }

    private MvcResult postSignup(String email, String verificationToken) throws Exception {
        return mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(email, REQUIRED_AGREEMENTS, verificationToken)))
                .andReturn();
    }

    private void signup(String email, String verificationToken) throws Exception {
        mockMvc.perform(post("/api/v1/auth/signup")
                        .contentType("application/json")
                        .content(signupJson(email, REQUIRED_AGREEMENTS, verificationToken)))
                .andExpect(status().isCreated());
    }

    private String sendAndConfirm(String email) throws Exception {
        sendCode(email);
        return confirmCode(email);
    }

    private void sendCode(String email) throws Exception {
        // 직전 발송을 재발송 간격 밖으로 옮겨, 기존 가입 테스트가 임시 60초를 기다리지 않게 한다.
        ageChallengeIfPresent(email);
        mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content(sendJson(email)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.verificationToken").doesNotExist())
                .andExpect(jsonPath("$.expiresAt").isNotEmpty());
    }

    private MvcResult postSend(String email) throws Exception {
        return mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content(sendJson(email)))
                .andReturn();
    }

    private void confirmWrong(String email, int httpStatus, int code) throws Exception {
        String wrongCode = "000000".equals(sentCode.get()) ? "000001" : "000000";
        mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content(confirmJson(email, wrongCode)))
                .andExpect(status().is(httpStatus))
                .andExpect(jsonPath("$.status").value(httpStatus))
                .andExpect(jsonPath("$.code").value(code))
                .andExpect(content().string(not(containsString(wrongCode))));
    }

    private static String sendJson(String email) {
        return """
                {"email":"%s","purpose":"SIGNUP"}
                """.formatted(email);
    }

    private void ageChallengeIfPresent(String email) {
        jdbcTemplate.update("""
                UPDATE email_challenge
                SET created_at = DATE_SUB(NOW(6), INTERVAL 2 MINUTE)
                WHERE email = ? AND purpose = 'SIGNUP'
                """, email);
    }

    private void seedAgedChallenge(String email) {
        jdbcTemplate.update("""
                INSERT INTO email_challenge (email, purpose, code_hash, expires_at, created_at)
                VALUES (?, 'SIGNUP', 'seed-hash', DATE_ADD(NOW(6), INTERVAL 10 MINUTE),
                        DATE_SUB(NOW(6), INTERVAL 2 MINUTE))
                """, email);
    }

    private String confirmCode(String email) throws Exception {
        String body = mockMvc.perform(post("/api/v1/email/verifications")
                        .contentType("application/json")
                        .content(confirmJson(email, sentCode.get())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.verificationToken").isNotEmpty())
                .andExpect(jsonPath("$.verificationCode").doesNotExist())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String token = JsonPath.read(body, "$.verificationToken");
        assertThat(token).isNotEqualTo(sentCode.get());
        String storedHash = latestCodeHash(email);
        assertThat(storedHash).doesNotContain(token);
        assertThat(oneWayHasher.matches(token, storedHash)).isTrue();
        assertThat(oneWayHasher.matches(sentCode.get(), storedHash)).isFalse();
        return token;
    }

    private String latestCodeHash(String email) {
        return jdbcTemplate.queryForObject(
                "SELECT code_hash FROM email_challenge WHERE email = ? ORDER BY id DESC LIMIT 1",
                String.class,
                email);
    }

    private static String signupJson(String email, String agreements) {
        return signupJson(email, agreements, null);
    }

    private static String signupJson(String email, String agreements, String verificationToken) {
        return signupJson(email, agreements, verificationToken, "Password123!");
    }

    private static String signupJson(
            String email,
            String agreements,
            String verificationToken,
            String password) {
        String tokenJson = verificationToken == null
                ? ""
                : "\n  \"verificationToken\": \"%s\",".formatted(verificationToken);
        return """
                {
                  "email": "%s",%s
                  "password": "%s",
                  "preferredLanguage": "ko",
                  "agreements": %s
                }
                """.formatted(email, tokenJson, password, agreements);
    }

    private static String confirmJson(String email, String code) {
        return """
                {"email":"%s","purpose":"SIGNUP","verificationCode":"%s"}
                """.formatted(email, code);
    }

    private String email() {
        String email = "signup-it-" + UUID.randomUUID() + "@example.com";
        emails.add(email);
        return email;
    }

    private void openSignupLimit(String email) {
        jdbcTemplate.update(
                """
                INSERT INTO email_verification_limit (email, purpose, failed_attempt_count)
                VALUES (?, 'SIGNUP', 0)
                """,
                email);
    }

    private long exactMemberCount(String email) {
        return count("SELECT COUNT(*) FROM member WHERE BINARY email = ?", email);
    }

    private long memberCount(String email) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM member WHERE email = ?",
                Long.class,
                email);
        return count == null ? 0L : count;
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

    private long challengeCount(String email) {
        return count("SELECT COUNT(*) FROM email_challenge WHERE email = ?", email);
    }

    private long consumedProofCount(String email) {
        return count(
                "SELECT COUNT(*) FROM email_challenge WHERE email = ? AND member_uuid IS NOT NULL",
                email);
    }

    private long limitCount(String email) {
        return count("SELECT COUNT(*) FROM email_verification_limit WHERE email = ?", email);
    }

    private int failureCount(String email) {
        Integer count = jdbcTemplate.queryForObject(
                """
                SELECT failed_attempt_count
                FROM email_verification_limit
                WHERE email = ? AND purpose = 'SIGNUP'
                """,
                Integer.class,
                email);
        return count == null ? 0 : count;
    }

    private LocalDateTime lockedUntil(String email) {
        return jdbcTemplate.queryForObject(
                """
                SELECT locked_until
                FROM email_verification_limit
                WHERE email = ? AND purpose = 'SIGNUP'
                """,
                LocalDateTime.class,
                email);
    }

    private LocalDateTime latestExpiresAt(String email) {
        return jdbcTemplate.queryForObject(
                "SELECT expires_at FROM email_challenge WHERE email = ? ORDER BY id DESC LIMIT 1",
                LocalDateTime.class,
                email);
    }

    private LocalDateTime latestConsumedAt(String email) {
        return jdbcTemplate.queryForObject(
                "SELECT consumed_at FROM email_challenge WHERE email = ? ORDER BY id DESC LIMIT 1",
                LocalDateTime.class,
                email);
    }

    private long count(String sql, String email) {
        Long count = jdbcTemplate.queryForObject(sql, Long.class, email);
        return count == null ? 0L : count;
    }
}
