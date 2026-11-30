package com.spark.user.auth.service;

import com.spark.user.auth.CurrentMember;
import com.spark.user.auth.LoginAccessToken;
import com.spark.user.auth.dto.request.AuthSignupRequestDto;
import com.spark.user.auth.dto.request.TermsAgreementRequestDto;
import com.spark.user.common.crypto.OneWayHasher;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.email.entity.EmailChallenge;
import com.spark.user.email.service.EmailVerificationService;
import com.spark.user.member.repository.MemberCredentialRepository;
import com.spark.user.member.repository.MemberRepository;
import com.spark.user.terms.entity.TermsDocument;
import com.spark.user.terms.repository.MemberTermsAgreementRepository;
import com.spark.user.terms.service.TermsService;
import com.spark.user.user.dto.response.UserResponseDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceSignupTest {

    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final MemberCredentialRepository credentialRepository = mock(MemberCredentialRepository.class);
    private final MemberTermsAgreementRepository agreementRepository = mock(MemberTermsAgreementRepository.class);
    private final EmailVerificationService emailVerificationService = mock(EmailVerificationService.class);
    private final TermsService termsService = mock(TermsService.class);
    private final OneWayHasher hasher = mock(OneWayHasher.class);
    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(
                providerOf(memberRepository),
                providerOf(credentialRepository),
                providerOf(agreementRepository),
                emailVerificationService,
                termsService,
                hasher,
                providerOf((LoginAccessToken) null),
                new CurrentMember());
        when(memberRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(credentialRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(agreementRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(hasher.hash(any())).thenReturn("hash");
    }

    @Test
    void rejectsUtf8PasswordOver72BytesBeforeHashing() {
        when(emailVerificationService.requireConsumableSignupProof(any(), any()))
                .thenThrow(new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED));

        assertRejectedBeforeHash("a".repeat(73));
        assertRejectedBeforeHash("가".repeat(25));

        assertThat("a".repeat(72).getBytes(StandardCharsets.UTF_8)).hasSize(72);
        assertThat("가".repeat(24).getBytes(StandardCharsets.UTF_8)).hasSize(72);
        assertReachesProof("a".repeat(72));
        assertReachesProof("가".repeat(24));
        verify(hasher, never()).hash(any());
        verify(memberRepository, never()).saveAndFlush(any());
    }

    @Test
    void blocksSignupWithoutVerification() {
        doThrow(new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED))
                .when(emailVerificationService)
                .requireConsumableSignupProof("user@example.com", "verification-token");

        assertThatThrownBy(() -> authService.signup(signupRequest(List.of(agreed(serviceId())))))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);
        verify(memberRepository, never()).saveAndFlush(any());
    }

    @Test
    void blocksExpiredAndUsedProofs() {
        doThrow(new BusinessException(ErrorCode.EMAIL_VERIFICATION_EXPIRED))
                .when(emailVerificationService)
                .requireConsumableSignupProof("user@example.com", "verification-token");
        assertThatThrownBy(() -> authService.signup(signupRequest(List.of(agreed(serviceId())))))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_VERIFICATION_EXPIRED);

        doThrow(new BusinessException(ErrorCode.EMAIL_VERIFICATION_ALREADY_USED))
                .when(emailVerificationService)
                .requireConsumableSignupProof("user@example.com", "verification-token");
        assertThatThrownBy(() -> authService.signup(signupRequest(List.of(agreed(serviceId())))))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_VERIFICATION_ALREADY_USED);
    }

    @Test
    void blocksMissingRequiredTermsBeforeSave() {
        allowProof();
        TermsDocument serviceTerms = document(serviceId(), "SERVICE", true);
        TermsDocument privacyTerms = document(privacyId(), "PRIVACY", true);
        when(termsService.findCurrentDocuments()).thenReturn(List.of(serviceTerms, privacyTerms));

        assertThatThrownBy(() -> authService.signup(signupRequest(List.of(agreed(serviceId())))))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.REQUIRED_TERMS_NOT_AGREED);
        verify(memberRepository, never()).saveAndFlush(any());
    }

    @Test
    void blocksDuplicateEmailAndNickname() {
        allowProof();
        TermsDocument serviceTerms = document(serviceId(), "SERVICE", true);
        when(termsService.findCurrentDocuments()).thenReturn(List.of(serviceTerms));
        when(memberRepository.existsByEmail("user@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.signup(signupRequest(List.of(agreed(serviceId())))))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.DUPLICATE_EMAIL);

        when(memberRepository.existsByEmail("user@example.com")).thenReturn(false);
        when(memberRepository.existsByNickname("respark")).thenReturn(true);
        assertThatThrownBy(() -> authService.signup(signupRequest(List.of(agreed(serviceId())))))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.DUPLICATE_NICKNAME);
        verify(memberRepository, never()).saveAndFlush(any());
    }

    @Test
    void savesMemberCredentialAndAgreementsForVerifiedEmail() {
        EmailChallenge proof = allowProof();
        TermsDocument serviceTerms = document(serviceId(), "SERVICE", true);
        TermsDocument marketingTerms = document(marketingId(), "MARKETING", false);
        when(termsService.findCurrentDocuments()).thenReturn(List.of(serviceTerms, marketingTerms));

        UserResponseDto response = authService.signup(signupRequest(List.of(
                agreed(serviceId()),
                new TermsAgreementRequestDto(marketingId(), false))));

        assertThat(response.getUserId()).isNotNull();
        assertThat(response.getEmailVerifiedAt()).isEqualTo(proof.getConsumedAt());
        assertThat(response.getStatus()).isEqualTo("ACTIVE");
        verify(credentialRepository).saveAndFlush(any());
        verify(agreementRepository, org.mockito.Mockito.times(2)).saveAndFlush(any());
        verify(emailVerificationService).consumeSignupProof(proof, response.getUserId());
    }

    private void assertRejectedBeforeHash(String password) {
        AuthSignupRequestDto request = signupRequest(List.of(agreed(serviceId())));
        request.setPassword(password);
        assertThatThrownBy(() -> authService.signup(request))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.PASSWORD_TOO_LONG);
        verify(emailVerificationService, never()).requireConsumableSignupProof(any(), any());
        verify(hasher, never()).hash(any());
    }

    private void assertReachesProof(String password) {
        AuthSignupRequestDto request = signupRequest(List.of(agreed(serviceId())));
        request.setPassword(password);
        assertThatThrownBy(() -> authService.signup(request))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);
    }

    private EmailChallenge allowProof() {
        EmailChallenge proof = EmailChallenge.issue(
                "user@example.com",
                "SIGNUP",
                "hash",
                LocalDateTime.of(2026, 11, 29, 10, 10));
        proof.consume(LocalDateTime.of(2026, 11, 29, 10, 1));
        when(emailVerificationService.requireConsumableSignupProof("user@example.com", "verification-token"))
                .thenReturn(proof);
        return proof;
    }

    private static AuthSignupRequestDto signupRequest(List<TermsAgreementRequestDto> agreements) {
        return new AuthSignupRequestDto(
                " user@example.com ",
                "verification-token",
                " respark ",
                "Password123!",
                "ko",
                agreements);
    }

    private static TermsAgreementRequestDto agreed(UUID termsId) {
        return new TermsAgreementRequestDto(termsId, true);
    }

    private static TermsDocument document(UUID termsId, String code, boolean required) {
        TermsDocument document = mock(TermsDocument.class);
        when(document.getTermsUuid()).thenReturn(termsId);
        when(document.getTermsCode()).thenReturn(code);
        when(document.getVersionLabel()).thenReturn("2026-01");
        when(document.isRequiredFlag()).thenReturn(required);
        return document;
    }

    private static UUID serviceId() {
        return UUID.fromString("a1000001-0000-4000-8000-000000000001");
    }

    private static UUID privacyId() {
        return UUID.fromString("a1000001-0000-4000-8000-000000000002");
    }

    private static UUID marketingId() {
        return UUID.fromString("a1000001-0000-4000-8000-000000000004");
    }

    private static <T> ObjectProvider<T> providerOf(T value) {
        @SuppressWarnings("unchecked")
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(value);
        return provider;
    }
}
