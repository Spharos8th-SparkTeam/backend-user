package com.spark.user.email.service;

import com.spark.user.common.crypto.BCryptOneWayHasher;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.email.EmailSender;
import com.spark.user.email.EmailVerificationLimitProperties;
import com.spark.user.email.dto.request.EmailVerificationRequestDto;
import com.spark.user.email.entity.EmailChallenge;
import com.spark.user.email.entity.EmailVerificationLimit;
import com.spark.user.email.repository.EmailChallengeRepository;
import com.spark.user.email.repository.EmailVerificationLimitRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class EmailVerificationServiceTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-11-29T10:00:00Z"), ZoneOffset.UTC);
    private static final LocalDateTime NOW = LocalDateTime.now(CLOCK);

    private final EmailChallengeRepository repository = mock(EmailChallengeRepository.class);
    private final EmailVerificationLimitRepository limitRepository = mock(EmailVerificationLimitRepository.class);
    private final EmailSender emailSender = mock(EmailSender.class);
    private final BCryptOneWayHasher hasher = new BCryptOneWayHasher();
    private EmailVerificationService service;

    @BeforeEach
    void setUp() {
        @SuppressWarnings("unchecked")
        ObjectProvider<EmailVerificationService> self = mock(ObjectProvider.class);
        service = new EmailVerificationService(
                self,
                providerOf(repository),
                providerOf(limitRepository),
                new EmailVerificationLimitProperties(),
                hasher,
                emailSender,
                CLOCK);
        when(self.getObject()).thenReturn(service);
        when(repository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(limitRepository.findByEmailAndPurposeForUpdate(any(), any())).thenAnswer(invocation -> Optional.of(
                EmailVerificationLimit.open(invocation.getArgument(0), invocation.getArgument(1))));
    }

    @Test
    void sendStoresHashAndAsksSender() {
        EmailVerificationRequestDto request = new EmailVerificationRequestDto(
                " user@example.com ",
                "SIGNUP",
                null);

        var response = service.createEmailVerification(request);

        assertThat(response.getEmail()).isEqualTo("user@example.com");
        assertThat(response.getExpiresAt()).isEqualTo(NOW.plusMinutes(10));
        assertThat(response.getVerificationToken()).isNull();
        org.mockito.ArgumentCaptor<String> code = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(emailSender).sendVerificationCode(
                org.mockito.ArgumentMatchers.eq("user@example.com"),
                org.mockito.ArgumentMatchers.eq("SIGNUP"),
                org.mockito.ArgumentMatchers.eq(NOW.plusMinutes(10)),
                code.capture());
        assertThat(code.getValue()).hasSize(6);
        assertThat(response.getEmail()).doesNotContain(code.getValue());
        verify(limitRepository).insertIgnore("user@example.com", "SIGNUP");
    }

    @Test
    void sendFailurePropagatesWithoutIncludingCode() {
        doThrow(new IllegalStateException("이메일 발송 설정이 없습니다."))
                .when(emailSender)
                .sendVerificationCode(any(), any(), any(), any());
        EmailVerificationRequestDto request = new EmailVerificationRequestDto(
                "user@example.com",
                "SIGNUP",
                null);

        assertThatThrownBy(() -> service.createEmailVerification(request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("이메일 발송 설정이 없습니다.");
    }

    @Test
    void confirmConsumesMatchingCode() {
        EmailChallenge challenge = EmailChallenge.issue(
                "user@example.com",
                "SIGNUP",
                hasher.hash("123456"),
                NOW.plusMinutes(5));
        when(repository.findFirstByEmailAndPurposeOrderByChallengeIdDesc("user@example.com", "SIGNUP"))
                .thenReturn(Optional.of(challenge));

        var response = service.createEmailVerification(new EmailVerificationRequestDto(
                "user@example.com",
                "SIGNUP",
                "123456"));

        assertThat(challenge.getConsumedAt()).isEqualTo(NOW);
        assertThat(response.getExpiresAt()).isEqualTo(NOW.plusMinutes(5));
        assertThat(response.getVerificationToken()).isNotBlank();
        assertThat(response.getVerificationToken()).isNotEqualTo("123456");
        assertThat(hasher.matches(response.getVerificationToken(), challenge.verificationTokenHash())).isTrue();
        assertThat(hasher.matches("123456", challenge.verificationTokenHash())).isFalse();
        assertThat(challenge.verificationTokenHash()).doesNotContain(response.getVerificationToken());
        verify(limitRepository, never()).insertIgnore(any(), any());
    }

    @Test
    void confirmRejectsExpiredAndUsedChallenges() {
        EmailChallenge expired = EmailChallenge.issue(
                "expired@example.com",
                "SIGNUP",
                hasher.hash("123456"),
                NOW.minusMinutes(1));
        when(repository.findFirstByEmailAndPurposeOrderByChallengeIdDesc("expired@example.com", "SIGNUP"))
                .thenReturn(Optional.of(expired));
        assertThatThrownBy(() -> service.createEmailVerification(new EmailVerificationRequestDto(
                "expired@example.com",
                "SIGNUP",
                "123456")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_VERIFICATION_EXPIRED);

        EmailChallenge used = EmailChallenge.issue(
                "used@example.com",
                "SIGNUP",
                hasher.hash("123456"),
                NOW.plusMinutes(5));
        used.consume(NOW.minusMinutes(1));
        when(repository.findFirstByEmailAndPurposeOrderByChallengeIdDesc("used@example.com", "SIGNUP"))
                .thenReturn(Optional.of(used));
        assertThatThrownBy(() -> service.createEmailVerification(new EmailVerificationRequestDto(
                "used@example.com",
                "SIGNUP",
                "123456")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_VERIFICATION_ALREADY_USED);
    }

    @Test
    void confirmTrimsEmailAndRejectsDifferentStoredAddress() {
        EmailChallenge challenge = EmailChallenge.issue(
                "user@example.com",
                "SIGNUP",
                hasher.hash("123456"),
                NOW.plusMinutes(5));
        when(repository.findFirstByEmailAndPurposeOrderByChallengeIdDesc("user@example.com", "SIGNUP"))
                .thenReturn(Optional.of(challenge));

        var response = service.createEmailVerification(new EmailVerificationRequestDto(
                " user@example.com ",
                "SIGNUP",
                "123456"));

        assertThat(response.getEmail()).isEqualTo("user@example.com");
        assertThat(response.getVerificationToken()).isNotBlank();
        verify(limitRepository, never()).insertIgnore(any(), any());

        EmailVerificationLimit storedLimit = EmailVerificationLimit.open("User@Example.com", "SIGNUP");
        when(limitRepository.findByEmailAndPurposeForUpdate("user@example.com", "SIGNUP"))
                .thenReturn(Optional.of(storedLimit));
        EmailChallenge stored = EmailChallenge.issue(
                "User@Example.com",
                "SIGNUP",
                hasher.hash("123456"),
                NOW.plusMinutes(5));
        when(repository.findFirstByEmailAndPurposeOrderByChallengeIdDesc("user@example.com", "SIGNUP"))
                .thenReturn(Optional.of(stored));

        assertThatThrownBy(() -> service.createEmailVerification(new EmailVerificationRequestDto(
                "user@example.com",
                "SIGNUP",
                "123456")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VERIFICATION_NOT_FOUND);
        assertThat(stored.getConsumedAt()).isNull();
        assertThat(storedLimit.getFailedAttemptCount()).isZero();
        assertThat(hasher.matches("123456", stored.verificationCodeHash())).isTrue();
        verify(repository, never()).saveAndFlush(stored);
        verify(limitRepository, never()).saveAndFlush(storedLimit);
        verify(limitRepository, never()).insertIgnore(any(), any());
    }

    @Test
    void blankCodeIsConfirmErrorWithoutSending() {
        EmailChallenge confirmed = EmailChallenge.issue(
                "user@example.com",
                "SIGNUP",
                hasher.hash("issued-token"),
                NOW.plusMinutes(5));
        confirmed.replaceVerificationCodeWithToken(hasher.hash("issued-token"), NOW);
        when(repository.findFirstByEmailAndPurposeOrderByChallengeIdDesc("user@example.com", "SIGNUP"))
                .thenReturn(Optional.of(confirmed));

        for (String code : List.of("", " ", "   ")) {
            assertThat(new EmailVerificationRequestDto("user@example.com", "SIGNUP", code).confirmationRequested())
                    .isTrue();
            assertThatThrownBy(() -> service.createEmailVerification(new EmailVerificationRequestDto(
                    "user@example.com",
                    "SIGNUP",
                    code)))
                    .extracting("errorCode")
                    .isEqualTo(ErrorCode.INVALID_VERIFICATION_CODE);
        }
        assertThat(new EmailVerificationRequestDto("user@example.com", "SIGNUP", null).confirmationRequested())
                .isFalse();
        verify(emailSender, never()).sendVerificationCode(any(), any(), any(), any());
        verify(repository, never()).saveAndFlush(any());
        verify(limitRepository, never()).insertIgnore(any(), any());
        verify(repository, never()).findFirstByEmailAndPurposeOrderByChallengeIdDesc(any(), any());
        assertThat(service.requireConsumableSignupProof("user@example.com", "issued-token")).isSameAs(confirmed);
        assertThat(confirmed.getMemberUuid()).isNull();
    }

    @Test
    void confirmWithoutLimitRowDoesNotCreateRows() {
        when(limitRepository.findByEmailAndPurposeForUpdate("missing@example.com", "SIGNUP"))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.createEmailVerification(new EmailVerificationRequestDto(
                "missing@example.com",
                "SIGNUP",
                "123456")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.VERIFICATION_NOT_FOUND);
        verify(limitRepository, never()).insertIgnore(any(), any());
        verify(repository, never()).saveAndFlush(any());
        verify(repository, never()).findFirstByEmailAndPurposeOrderByChallengeIdDesc(any(), any());
        verify(emailSender, never()).sendVerificationCode(any(), any(), any(), any());
    }

    @Test
    void passwordAndWithdrawPurposesIssueOneTimeToken() {
        for (String purpose : List.of("PASSWORD_RESET", "PASSWORD_CHANGE", "WITHDRAW")) {
            EmailChallenge challenge = EmailChallenge.issue(
                    "user@example.com",
                    purpose,
                    hasher.hash("123456"),
                    NOW.plusMinutes(5));
            when(repository.findFirstByEmailAndPurposeOrderByChallengeIdDesc(any(), any()))
                    .thenReturn(Optional.empty());
            when(repository.findFirstByEmailAndPurposeOrderByChallengeIdDesc("user@example.com", purpose))
                    .thenReturn(Optional.of(challenge));

            var sent = service.createEmailVerification(new EmailVerificationRequestDto(
                    "user@example.com",
                    purpose,
                    null));
            assertThat(sent.getVerificationToken()).isNull();
            verify(emailSender).sendVerificationCode(eq("user@example.com"), eq(purpose), any(), any());

            var confirmed = service.createEmailVerification(new EmailVerificationRequestDto(
                    "user@example.com",
                    purpose,
                    "123456"));
            assertThat(confirmed.getVerificationToken()).isNotBlank();
            assertThat(service.requireConsumableProof(
                    "user@example.com",
                    purpose,
                    confirmed.getVerificationToken())).isSameAs(challenge);
            assertThatThrownBy(() -> service.requireConsumableProof(
                    "other@example.com",
                    purpose,
                    confirmed.getVerificationToken()))
                    .extracting("errorCode")
                    .isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);
            assertThatThrownBy(() -> service.requireConsumableProof(
                    "user@example.com",
                    "SIGNUP",
                    confirmed.getVerificationToken()))
                    .extracting("errorCode")
                    .isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);
        }
    }

    @Test
    void unsupportedPurposeIsRejectedBeforeSendOrConfirm() {
        assertThatThrownBy(() -> service.createEmailVerification(new EmailVerificationRequestDto(
                "user@example.com",
                "OTHER",
                null)))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_PURPOSE_NOT_SUPPORTED);
        assertThatThrownBy(() -> service.createEmailVerification(new EmailVerificationRequestDto(
                "user@example.com",
                "OTHER",
                "123456")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_PURPOSE_NOT_SUPPORTED);
        verify(emailSender, never()).sendVerificationCode(any(), eq("OTHER"), any(), any());
        verify(repository, never()).saveAndFlush(any());
    }

    @Test
    void signupSendRejectsIntervalAndHourlyLimitBeforeSaving() {
        when(repository.countSendsInWindow(anyString(), anyString(), anyLong())).thenReturn(1L);
        when(repository.findLatestSendInsideInterval(anyString(), anyString(), anyLong()))
                .thenReturn(List.of(1L));

        assertThatThrownBy(() -> service.createEmailVerification(new EmailVerificationRequestDto(
                "user@example.com",
                "SIGNUP",
                null)))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_SEND_TOO_FREQUENT);
        verify(repository, never()).saveAndFlush(any());
        verify(emailSender, never()).sendVerificationCode(any(), any(), any(), any());

        when(repository.countSendsInWindow(anyString(), anyString(), anyLong())).thenReturn(5L);
        when(repository.findLatestSendInsideInterval(anyString(), anyString(), anyLong()))
                .thenReturn(List.of(0L));
        assertThatThrownBy(() -> service.createEmailVerification(new EmailVerificationRequestDto(
                "user@example.com",
                "SIGNUP",
                null)))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_SEND_LIMIT_EXCEEDED);
        verify(emailSender, never()).sendVerificationCode(any(), any(), any(), any());
    }

    @Test
    void wrongSignupCodeRecordsFailureWithoutConsumingChallenge() {
        EmailVerificationLimit limit = EmailVerificationLimit.open("user@example.com", "SIGNUP");
        when(limitRepository.findByEmailAndPurposeForUpdate("user@example.com", "SIGNUP"))
                .thenReturn(Optional.of(limit));
        EmailChallenge challenge = EmailChallenge.issue(
                "user@example.com",
                "SIGNUP",
                hasher.hash("123456"),
                NOW.plusMinutes(5));
        when(repository.findFirstByEmailAndPurposeOrderByChallengeIdDesc("user@example.com", "SIGNUP"))
                .thenReturn(Optional.of(challenge));

        assertThatThrownBy(() -> service.createEmailVerification(new EmailVerificationRequestDto(
                "user@example.com",
                "SIGNUP",
                "000000")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_VERIFICATION_CODE);

        assertThat(limit.getFailedAttemptCount()).isEqualTo(1);
        assertThat(limit.getLockedUntil()).isNull();
        assertThat(challenge.getConsumedAt()).isNull();
        assertThat(hasher.matches("123456", challenge.verificationCodeHash())).isTrue();
        verify(repository, never()).saveAndFlush(any());

        for (int attempt = 0; attempt < 3; attempt++) {
            assertThat(limit.recordFailure(NOW, 5, Duration.ofMinutes(15))).isFalse();
        }
        assertThat(limit.getFailedAttemptCount()).isEqualTo(4);
        assertThatThrownBy(() -> service.createEmailVerification(new EmailVerificationRequestDto(
                "user@example.com",
                "SIGNUP",
                "000000")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_VERIFICATION_ATTEMPT_LIMIT);
        assertThat(limit.getFailedAttemptCount()).isEqualTo(5);
        assertThat(limit.isLocked(NOW)).isTrue();
        assertThat(challenge.getConsumedAt()).isNull();
    }

    @Test
    void resendDoesNotClearSignupFailures() {
        EmailVerificationLimit limit = EmailVerificationLimit.open("user@example.com", "SIGNUP");
        limit.recordFailure(NOW, 5, Duration.ofMinutes(15));
        when(limitRepository.findByEmailAndPurposeForUpdate("user@example.com", "SIGNUP"))
                .thenReturn(Optional.of(limit));
        when(repository.countSendsInWindow("user@example.com", "SIGNUP", 3600L)).thenReturn(1L);
        when(repository.findLatestSendInsideInterval("user@example.com", "SIGNUP", 60L)).thenReturn(List.of(0L));

        service.createEmailVerification(new EmailVerificationRequestDto("user@example.com", "SIGNUP", null));

        assertThat(limit.getFailedAttemptCount()).isEqualTo(1);
        assertThat(limit.getLockedUntil()).isNull();
    }

    @Test
    void signupProofUsesLatestChallengeTokenOnly() {
        assertThatThrownBy(() -> service.requireConsumableSignupProof("user@example.com", " "))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);
        verify(repository, never()).findFirstByEmailAndPurposeOrderByChallengeIdDesc(any(), any());

        EmailChallenge pending = EmailChallenge.issue(
                "pending@example.com",
                "SIGNUP",
                hasher.hash("123456"),
                NOW.plusMinutes(5));
        when(repository.findFirstByEmailAndPurposeOrderByChallengeIdDesc("pending@example.com", "SIGNUP"))
                .thenReturn(Optional.of(pending));
        assertThatThrownBy(() -> service.requireConsumableSignupProof("pending@example.com", "123456"))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);
        assertThat(pending.getMemberUuid()).isNull();

        EmailChallenge confirmed = EmailChallenge.issue(
                "user@example.com",
                "SIGNUP",
                hasher.hash("123456"),
                NOW.plusMinutes(5));
        confirmed.replaceVerificationCodeWithToken(hasher.hash("verification-token"), NOW);
        when(repository.findFirstByEmailAndPurposeOrderByChallengeIdDesc("user@example.com", "SIGNUP"))
                .thenReturn(Optional.of(confirmed));
        assertThat(service.requireConsumableSignupProof(" user@example.com ", "verification-token")).isSameAs(confirmed);
        assertThat(service.requireConsumableSignupProof("user@example.com", "verification-token")).isSameAs(confirmed);

        EmailChallenge mixedCase = EmailChallenge.issue(
                "User@Example.com",
                "SIGNUP",
                hasher.hash("unused"),
                NOW.plusMinutes(5));
        mixedCase.replaceVerificationCodeWithToken(hasher.hash("case-token"), NOW);
        when(repository.findFirstByEmailAndPurposeOrderByChallengeIdDesc("user@example.com", "SIGNUP"))
                .thenReturn(Optional.of(mixedCase));
        assertThatThrownBy(() -> service.requireConsumableSignupProof("user@example.com", "case-token"))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);
        assertThat(mixedCase.getMemberUuid()).isNull();
        when(repository.findFirstByEmailAndPurposeOrderByChallengeIdDesc("User@Example.com", "SIGNUP"))
                .thenReturn(Optional.of(mixedCase));
        assertThat(service.requireConsumableSignupProof("User@Example.com", "case-token")).isSameAs(mixedCase);
        verify(repository, never()).findAll();

        assertThatThrownBy(() -> service.requireConsumableSignupProof("user@example.com", "other-token"))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);
        assertThatThrownBy(() -> service.requireConsumableSignupProof("user@example.com", "123456"))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);

        EmailChallenge expired = EmailChallenge.issue(
                "expired@example.com",
                "SIGNUP",
                hasher.hash("unused"),
                NOW.minusMinutes(1));
        expired.replaceVerificationCodeWithToken(hasher.hash("expired-token"), NOW.minusMinutes(2));
        when(repository.findFirstByEmailAndPurposeOrderByChallengeIdDesc("expired@example.com", "SIGNUP"))
                .thenReturn(Optional.of(expired));
        assertThatThrownBy(() -> service.requireConsumableSignupProof("expired@example.com", "expired-token"))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_VERIFICATION_EXPIRED);

        EmailChallenge used = EmailChallenge.issue(
                "used@example.com",
                "SIGNUP",
                hasher.hash("unused"),
                NOW.plusMinutes(5));
        used.replaceVerificationCodeWithToken(hasher.hash("used-token"), NOW.minusMinutes(1));
        used.attachToMember(UUID.randomUUID());
        when(repository.findFirstByEmailAndPurposeOrderByChallengeIdDesc("used@example.com", "SIGNUP"))
                .thenReturn(Optional.of(used));
        assertThatThrownBy(() -> service.requireConsumableSignupProof("used@example.com", "used-token"))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_VERIFICATION_ALREADY_USED);
    }

    @Test
    void socialSignupProofCannotBeUsedForEmailSignup() {
        EmailChallenge challenge = EmailChallenge.issue(
                "user@example.com",
                "SOCIAL_SIGNUP",
                hasher.hash("123456"),
                NOW.plusMinutes(5));
        when(repository.findFirstByEmailAndPurposeOrderByChallengeIdDesc("user@example.com", "SOCIAL_SIGNUP"))
                .thenReturn(Optional.of(challenge));

        var response = service.createEmailVerification(new EmailVerificationRequestDto(
                "user@example.com",
                "SOCIAL_SIGNUP",
                "123456"));

        assertThat(response.getVerificationToken()).isNotBlank();
        assertThat(service.requireConsumableSocialSignupProof(
                "user@example.com",
                response.getVerificationToken())).isSameAs(challenge);
        when(repository.findFirstByEmailAndPurposeOrderByChallengeIdDesc("user@example.com", "SIGNUP"))
                .thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.requireConsumableSignupProof(
                "user@example.com",
                response.getVerificationToken()))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);
    }

    private static <T> ObjectProvider<T> providerOf(T value) {
        @SuppressWarnings("unchecked")
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(value);
        return provider;
    }
}
