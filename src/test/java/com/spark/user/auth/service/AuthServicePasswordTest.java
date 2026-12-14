package com.spark.user.auth.service;

import com.spark.user.auth.CurrentMember;
import com.spark.user.auth.LoginAccessToken;
import com.spark.user.auth.google.GoogleIdTokenVerifier;
import com.spark.user.auth.dto.request.AuthLoginRequestDto;
import com.spark.user.auth.dto.request.AuthPasswordResetRequestDto;
import com.spark.user.auth.dto.request.AuthPasswordUpdateRequestDto;
import com.spark.user.common.crypto.BCryptOneWayHasher;
import com.spark.user.common.crypto.OneWayHasher;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.email.entity.EmailChallenge;
import com.spark.user.email.service.EmailVerificationService;
import com.spark.user.member.entity.Member;
import com.spark.user.member.entity.MemberCredential;
import com.spark.user.member.repository.MemberCredentialRepository;
import com.spark.user.member.repository.MemberRepository;
import com.spark.user.member.repository.MemberSocialAccountRepository;
import com.spark.user.terms.repository.MemberTermsAgreementRepository;
import com.spark.user.terms.service.TermsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServicePasswordTest {

    private static final String EMAIL = "user@example.com";
    private static final String OLD_PASSWORD = "OldPassword1!";
    private static final String NEW_PASSWORD = "NewPassword1!";

    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final MemberCredentialRepository credentialRepository = mock(MemberCredentialRepository.class);
    private final EmailVerificationService emailVerificationService = mock(EmailVerificationService.class);
    private final CurrentMember currentMember = mock(CurrentMember.class);
    private final LoginSessionStore loginSessionStore = mock(LoginSessionStore.class);
    private final OneWayHasher hasher = new BCryptOneWayHasher();
    private AuthService authService;
    private Member member;
    private MemberCredential credential;

    @BeforeEach
    void setUp() {
        member = Member.createForSignup(EMAIL, "respark", "ko");
        credential = MemberCredential.create(member.getMemberUuid(), hasher.hash(OLD_PASSWORD));
        when(memberRepository.findByEmail(EMAIL)).thenReturn(Optional.of(member));
        when(memberRepository.findByMemberUuid(member.getMemberUuid())).thenReturn(Optional.of(member));
        when(credentialRepository.findById(member.getMemberUuid())).thenReturn(Optional.of(credential));
        when(credentialRepository.findByMemberUuidForUpdate(any()))
                .thenAnswer(invocation -> credentialRepository.findById(invocation.getArgument(0)));
        when(credentialRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(currentMember.requireMemberUuid()).thenReturn(member.getMemberUuid());
        authService = new AuthService(
                providerOf(memberRepository),
                providerOf(credentialRepository),
                providerOf(mock(MemberTermsAgreementRepository.class)),
                emailVerificationService,
                mock(TermsService.class),
                hasher,
                Clock.systemUTC(),
                new SignupNicknameGenerator(() -> "freshname01"),
                providerOf((PlatformTransactionManager) null),
                providerOf((LoginAccessToken) null),
                loginSessionStore,
                currentMember,
                providerOf(mock(MemberSocialAccountRepository.class)),
                mock(GoogleIdTokenVerifier.class));
    }

    @Test
    void resetRejectsWrongProofAndKeepsOldPassword() {
        when(emailVerificationService.requireConsumableProof(EMAIL, "PASSWORD_RESET", "wrong-token"))
                .thenThrow(new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED));

        assertThatThrownBy(() -> authService.resetPassword(
                new AuthPasswordResetRequestDto(EMAIL, "wrong-token", NEW_PASSWORD)))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);

        verify(credentialRepository, never()).saveAndFlush(any());
        verify(emailVerificationService, never()).consumeSignupProof(any(), any());
        verify(loginSessionStore, never()).revokeAll(any());
        assertThat(hasher.matches(OLD_PASSWORD, credential.getPasswordHash())).isTrue();
        assertThat(authService.authenticateEmailLogin(new AuthLoginRequestDto(EMAIL, OLD_PASSWORD))
                .getMemberUuid()).isEqualTo(member.getMemberUuid());
    }

    @Test
    void resetReplacesHashOnceAndOldPasswordFails() {
        EmailChallenge proof = confirmedProof("PASSWORD_RESET");
        when(emailVerificationService.requireConsumableProof(EMAIL, "PASSWORD_RESET", "good-token"))
                .thenReturn(proof)
                .thenThrow(new BusinessException(ErrorCode.EMAIL_VERIFICATION_ALREADY_USED));

        authService.resetPassword(new AuthPasswordResetRequestDto(EMAIL, "good-token", NEW_PASSWORD));

        verify(emailVerificationService).consumeSignupProof(proof, member.getMemberUuid());
        verify(loginSessionStore).revokeAll(member.getMemberUuid());
        assertThat(hasher.matches(OLD_PASSWORD, credential.getPasswordHash())).isFalse();
        assertThat(hasher.matches(NEW_PASSWORD, credential.getPasswordHash())).isTrue();
        assertThatThrownBy(() -> authService.authenticateEmailLogin(new AuthLoginRequestDto(EMAIL, OLD_PASSWORD)))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_EMAIL_OR_PASSWORD);
        assertThat(authService.authenticateEmailLogin(new AuthLoginRequestDto(EMAIL, NEW_PASSWORD))
                .getMemberUuid()).isEqualTo(member.getMemberUuid());

        assertThatThrownBy(() -> authService.resetPassword(
                new AuthPasswordResetRequestDto(EMAIL, "good-token", "AnotherPass1!")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_VERIFICATION_ALREADY_USED);
        assertThat(hasher.matches(NEW_PASSWORD, credential.getPasswordHash())).isTrue();
    }

    @Test
    void changeRequiresCurrentPasswordAndMatchingProof() {
        EmailChallenge proof = confirmedProof("PASSWORD_CHANGE");
        when(emailVerificationService.requireConsumableProof(EMAIL, "PASSWORD_CHANGE", "wrong-token"))
                .thenThrow(new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED));
        when(emailVerificationService.requireConsumableProof(EMAIL, "PASSWORD_CHANGE", "good-token"))
                .thenReturn(proof);

        assertThatThrownBy(() -> authService.updatePassword(
                new AuthPasswordUpdateRequestDto("wrong-password", NEW_PASSWORD, "wrong-token")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);
        verify(emailVerificationService, never()).consumeSignupProof(any(), any());

        assertThatThrownBy(() -> authService.updatePassword(
                new AuthPasswordUpdateRequestDto("wrong-password", NEW_PASSWORD, "good-token")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_EMAIL_OR_PASSWORD);
        verify(emailVerificationService, never()).consumeSignupProof(any(), any());
        verify(loginSessionStore, never()).revokeAll(any());
        assertThat(hasher.matches(OLD_PASSWORD, credential.getPasswordHash())).isTrue();

        authService.updatePassword(new AuthPasswordUpdateRequestDto(OLD_PASSWORD, NEW_PASSWORD, "good-token"));

        verify(emailVerificationService).consumeSignupProof(proof, member.getMemberUuid());
        verify(loginSessionStore).revokeAll(member.getMemberUuid());
        assertThat(hasher.matches(OLD_PASSWORD, credential.getPasswordHash())).isFalse();
        assertThat(hasher.matches(NEW_PASSWORD, credential.getPasswordHash())).isTrue();
        assertThatThrownBy(() -> authService.authenticateEmailLogin(new AuthLoginRequestDto(EMAIL, OLD_PASSWORD)))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_EMAIL_OR_PASSWORD);
        assertThat(authService.authenticateEmailLogin(new AuthLoginRequestDto(EMAIL, NEW_PASSWORD))
                .getMemberUuid()).isEqualTo(member.getMemberUuid());
    }

    @Test
    void resetAndChangeRejectNewPasswordBeforeProofOrSave() {
        assertThat("a".repeat(73).getBytes(StandardCharsets.UTF_8)).hasSizeGreaterThan(72);
        assertThatThrownBy(() -> authService.resetPassword(
                new AuthPasswordResetRequestDto(EMAIL, "good-token", "short")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_SIGNUP_PASSWORD);
        assertThatThrownBy(() -> authService.resetPassword(
                new AuthPasswordResetRequestDto(EMAIL, "good-token", "Abcdefghij1234567890A")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_SIGNUP_PASSWORD);
        assertThatThrownBy(() -> authService.resetPassword(
                new AuthPasswordResetRequestDto(EMAIL, "good-token", "Abcdef123@")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_SIGNUP_PASSWORD);
        assertThatThrownBy(() -> authService.resetPassword(
                new AuthPasswordResetRequestDto(EMAIL, "good-token", "a".repeat(73))))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.PASSWORD_TOO_LONG);
        assertThatThrownBy(() -> authService.updatePassword(
                new AuthPasswordUpdateRequestDto(OLD_PASSWORD, "short", "good-token")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_SIGNUP_PASSWORD);
        assertThatThrownBy(() -> authService.updatePassword(
                new AuthPasswordUpdateRequestDto("a".repeat(73), NEW_PASSWORD, "good-token")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.PASSWORD_TOO_LONG);

        when(emailVerificationService.requireConsumableProof(EMAIL, "PASSWORD_CHANGE", "good-token"))
                .thenThrow(new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED));
        assertThatThrownBy(() -> authService.updatePassword(
                new AuthPasswordUpdateRequestDto("short", NEW_PASSWORD, "good-token")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);

        verify(emailVerificationService, never()).consumeSignupProof(any(), any());
        verify(credentialRepository, never()).saveAndFlush(any());
        assertThat(hasher.matches(OLD_PASSWORD, credential.getPasswordHash())).isTrue();
        assertThat(authService.authenticateEmailLogin(new AuthLoginRequestDto(EMAIL, OLD_PASSWORD))
                .getMemberUuid()).isEqualTo(member.getMemberUuid());
    }

    @Test
    void publicResetUsesSameErrorForMissingSuspendedAndWithdrawn() {
        EmailChallenge proof = confirmedProof("PASSWORD_RESET");
        when(emailVerificationService.requireConsumableProof(EMAIL, "PASSWORD_RESET", "good-token"))
                .thenReturn(proof);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(Optional.empty());

        assertResetError(ErrorCode.INVALID_EMAIL_OR_PASSWORD);

        Member suspended = inactiveMember(true, false);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(Optional.of(suspended));
        assertResetError(ErrorCode.INVALID_EMAIL_OR_PASSWORD);

        Member withdrawn = inactiveMember(false, true);
        when(memberRepository.findByEmail(EMAIL)).thenReturn(Optional.of(withdrawn));
        assertResetError(ErrorCode.INVALID_EMAIL_OR_PASSWORD);

        verify(emailVerificationService, never()).consumeSignupProof(any(), any());
        verify(credentialRepository, never()).saveAndFlush(any());
        assertThat(hasher.matches(OLD_PASSWORD, credential.getPasswordHash())).isTrue();
    }

    @Test
    void authenticatedChangeKeepsSuspendedAndWithdrawn() {
        Member suspended = inactiveMember(true, false);
        when(memberRepository.findByMemberUuid(member.getMemberUuid())).thenReturn(Optional.of(suspended));
        assertThatThrownBy(() -> authService.updatePassword(
                new AuthPasswordUpdateRequestDto(OLD_PASSWORD, NEW_PASSWORD, "good-token")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEMBER_SUSPENDED);

        Member withdrawn = inactiveMember(false, true);
        when(memberRepository.findByMemberUuid(member.getMemberUuid())).thenReturn(Optional.of(withdrawn));
        assertThatThrownBy(() -> authService.updatePassword(
                new AuthPasswordUpdateRequestDto(OLD_PASSWORD, NEW_PASSWORD, "good-token")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEMBER_WITHDRAWN);

        verify(emailVerificationService, never()).requireConsumableProof(any(), any(), any());
        verify(emailVerificationService, never()).consumeSignupProof(any(), any());
        verify(credentialRepository, never()).saveAndFlush(any());
        assertThat(hasher.matches(OLD_PASSWORD, credential.getPasswordHash())).isTrue();
    }

    @Test
    void loginAndCurrentPasswordAcceptValueOutsideNewPolicy() {
        String legacyPassword = "password";
        MemberCredential legacyCredential = MemberCredential.create(
                member.getMemberUuid(),
                hasher.hash(legacyPassword));
        when(credentialRepository.findById(member.getMemberUuid())).thenReturn(Optional.of(legacyCredential));
        when(credentialRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));

        assertThat(authService.authenticateEmailLogin(new AuthLoginRequestDto(EMAIL, legacyPassword))
                .getMemberUuid()).isEqualTo(member.getMemberUuid());

        EmailChallenge proof = confirmedProof("PASSWORD_CHANGE");
        when(emailVerificationService.requireConsumableProof(EMAIL, "PASSWORD_CHANGE", "good-token"))
                .thenReturn(proof);

        authService.updatePassword(new AuthPasswordUpdateRequestDto(legacyPassword, NEW_PASSWORD, "good-token"));

        verify(emailVerificationService).consumeSignupProof(proof, member.getMemberUuid());
        verify(loginSessionStore).revokeAll(member.getMemberUuid());
        assertThat(hasher.matches(legacyPassword, legacyCredential.getPasswordHash())).isFalse();
        assertThat(hasher.matches(NEW_PASSWORD, legacyCredential.getPasswordHash())).isTrue();
        assertThatThrownBy(() -> authService.authenticateEmailLogin(
                new AuthLoginRequestDto(EMAIL, legacyPassword)))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_EMAIL_OR_PASSWORD);
        assertThat(authService.authenticateEmailLogin(new AuthLoginRequestDto(EMAIL, NEW_PASSWORD))
                .getMemberUuid()).isEqualTo(member.getMemberUuid());
    }

    private void assertResetError(ErrorCode errorCode) {
        assertThatThrownBy(() -> authService.resetPassword(
                new AuthPasswordResetRequestDto(EMAIL, "good-token", NEW_PASSWORD)))
                .extracting("errorCode")
                .isEqualTo(errorCode);
    }

    private static Member inactiveMember(boolean suspended, boolean withdrawn) {
        Member inactive = mock(Member.class);
        when(inactive.isSuspended()).thenReturn(suspended);
        when(inactive.isWithdrawn()).thenReturn(withdrawn);
        when(inactive.isActive()).thenReturn(false);
        return inactive;
    }

    private static EmailChallenge confirmedProof(String purpose) {
        EmailChallenge proof = EmailChallenge.issue(
                EMAIL,
                purpose,
                "hash",
                LocalDateTime.of(2026, 12, 6, 12, 0));
        proof.consume(LocalDateTime.of(2026, 12, 6, 11, 50));
        return proof;
    }

    private static <T> ObjectProvider<T> providerOf(T value) {
        @SuppressWarnings("unchecked")
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(value);
        return provider;
    }
}
