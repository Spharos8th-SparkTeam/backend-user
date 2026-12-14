package com.spark.user.auth.service;

import com.spark.user.auth.CurrentMember;
import com.spark.user.auth.LoginAccessToken;
import com.spark.user.auth.dto.request.AuthSocialLoginRequestDto;
import com.spark.user.auth.dto.request.AuthSocialSignupRequestDto;
import com.spark.user.auth.dto.request.TermsAgreementRequestDto;
import com.spark.user.auth.google.GoogleIdTokenVerifier;
import com.spark.user.auth.google.GoogleIdentity;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.common.error.SocialSignupRequiredException;
import com.spark.user.email.entity.EmailChallenge;
import com.spark.user.email.service.EmailVerificationService;
import com.spark.user.member.entity.Member;
import com.spark.user.member.entity.MemberSocialAccount;
import com.spark.user.member.repository.MemberCredentialRepository;
import com.spark.user.member.repository.MemberRepository;
import com.spark.user.member.repository.MemberSocialAccountRepository;
import com.spark.user.terms.entity.TermsDocument;
import com.spark.user.terms.repository.MemberTermsAgreementRepository;
import com.spark.user.terms.service.TermsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceSocialTest {

    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final MemberCredentialRepository credentialRepository = mock(MemberCredentialRepository.class);
    private final MemberSocialAccountRepository socialAccounts = mock(MemberSocialAccountRepository.class);
    private final MemberTermsAgreementRepository agreementRepository = mock(MemberTermsAgreementRepository.class);
    private final EmailVerificationService emailVerificationService = mock(EmailVerificationService.class);
    private final TermsService termsService = mock(TermsService.class);
    private final GoogleIdTokenVerifier googleIdTokenVerifier = mock(GoogleIdTokenVerifier.class);
    private final LoginAccessToken loginAccessToken = mock(LoginAccessToken.class);
    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(
                providerOf(memberRepository),
                providerOf(credentialRepository),
                providerOf(agreementRepository),
                emailVerificationService,
                termsService,
                mock(com.spark.user.common.crypto.OneWayHasher.class),
                Clock.systemUTC(),
                new com.spark.user.auth.service.SignupNicknameGenerator(() -> "freshname01"),
                providerOf((PlatformTransactionManager) null),
                providerOf(loginAccessToken),
                new MemoryLoginSessionStore(Clock.systemUTC(), java.time.Duration.ofDays(14)),
                new CurrentMember(),
                providerOf(socialAccounts),
                googleIdTokenVerifier);
        when(memberRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(socialAccounts.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(agreementRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(loginAccessToken.issue(any())).thenReturn("issued-access-token");
    }

    @Test
    void linkedActiveMemberReusesAccessTokenIssue() {
        Member member = Member.createForSignup("user@example.com", "freshname01", "ko");
        when(googleIdTokenVerifier.verify("good-token")).thenReturn(new GoogleIdentity("google-sub", "user@example.com"));
        when(socialAccounts.findByProviderAndProviderUserId("GOOGLE", "google-sub"))
                .thenReturn(Optional.of(MemberSocialAccount.link(member.getMemberUuid(), "GOOGLE", "google-sub")));
        when(memberRepository.findByMemberUuid(member.getMemberUuid())).thenReturn(Optional.of(member));

        var issued = authService.loginWithSocial(new AuthSocialLoginRequestDto("GOOGLE", "good-token"));

        assertThat(issued.getAccessToken()).isEqualTo("issued-access-token");
        assertThat(issued.getProfile().getUserId()).isEqualTo(member.getMemberUuid());
        verify(loginAccessToken).issue(member.getMemberUuid());
    }

    @Test
    void missingLinkDoesNotIssueToken() {
        when(googleIdTokenVerifier.verify("good-token")).thenReturn(new GoogleIdentity("google-sub", "User@Gmail.com"));
        when(socialAccounts.findByProviderAndProviderUserId("GOOGLE", "google-sub")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.loginWithSocial(
                new com.spark.user.auth.dto.request.AuthSocialLoginRequestDto("GOOGLE", "good-token")))
                .isInstanceOf(SocialSignupRequiredException.class)
                .satisfies(exception -> {
                    SocialSignupRequiredException required = (SocialSignupRequiredException) exception;
                    assertThat(required.getEmail()).isEqualTo("User@Gmail.com");
                    assertThat(required.isEmailInputRequired()).isFalse();
                    assertThat(required.isEmailVerificationRequired()).isFalse();
                });
        verify(loginAccessToken, never()).issue(any());
    }

    @Test
    void unverifiedGoogleEmailAsksForInput() {
        when(googleIdTokenVerifier.verify("good-token")).thenReturn(new GoogleIdentity("google-sub", null));
        when(socialAccounts.findByProviderAndProviderUserId("GOOGLE", "google-sub")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.loginWithSocial(
                new com.spark.user.auth.dto.request.AuthSocialLoginRequestDto("GOOGLE", "good-token")))
                .isInstanceOf(SocialSignupRequiredException.class)
                .extracting("email", "emailInputRequired", "emailVerificationRequired")
                .containsExactly(null, true, true);
    }

    @Test
    void verifiedExternalEmailRequiresProofAndRejectsSignupWithoutIt() {
        when(googleIdTokenVerifier.verify("good-token"))
                .thenReturn(new GoogleIdentity("google-sub", "user@naver.com", false));
        when(socialAccounts.findByProviderAndProviderUserId("GOOGLE", "google-sub")).thenReturn(Optional.empty());
        when(emailVerificationService.requireConsumableSocialSignupProof("user@naver.com", null))
                .thenThrow(new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED));

        assertThatThrownBy(() -> authService.loginWithSocial(
                new AuthSocialLoginRequestDto("GOOGLE", "good-token")))
                .isInstanceOf(SocialSignupRequiredException.class)
                .extracting("email", "emailInputRequired", "emailVerificationRequired")
                .containsExactly("user@naver.com", false, true);

        assertThatThrownBy(() -> authService.signupWithSocial(new AuthSocialSignupRequestDto(
                "GOOGLE",
                "good-token",
                "user@naver.com",
                null,
                "ko",
                List.of(new TermsAgreementRequestDto(serviceId(), true)))))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);
        verify(memberRepository, never()).saveAndFlush(any());
        verify(socialAccounts, never()).saveAndFlush(any());
        verify(credentialRepository, never()).saveAndFlush(any());
    }

    @Test
    void unverifiedPresentedEmailKeepsAddressAndRequiresVerification() {
        when(googleIdTokenVerifier.verify("good-token"))
                .thenReturn(new GoogleIdentity("google-sub", "user@gmail.com", false));
        when(socialAccounts.findByProviderAndProviderUserId("GOOGLE", "google-sub")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.loginWithSocial(
                new com.spark.user.auth.dto.request.AuthSocialLoginRequestDto("GOOGLE", "good-token")))
                .isInstanceOf(SocialSignupRequiredException.class)
                .extracting("email", "emailInputRequired", "emailVerificationRequired")
                .containsExactly("user@gmail.com", false, true);
    }

    @Test
    void suspendedAndWithdrawnLinksDoNotIssueToken() {
        Member suspended = Member.createForSignup("suspended@example.com", "name1", "ko");
        suspended.updateProfile(null, null, null);
        setStatus(suspended, "SUSPENDED");
        when(googleIdTokenVerifier.verify("good-token")).thenReturn(new GoogleIdentity("google-sub", "suspended@example.com"));
        when(socialAccounts.findByProviderAndProviderUserId("GOOGLE", "google-sub"))
                .thenReturn(Optional.of(MemberSocialAccount.link(suspended.getMemberUuid(), "GOOGLE", "google-sub")));
        when(memberRepository.findByMemberUuid(suspended.getMemberUuid())).thenReturn(Optional.of(suspended));

        assertThatThrownBy(() -> authService.loginWithSocial(
                new com.spark.user.auth.dto.request.AuthSocialLoginRequestDto("GOOGLE", "good-token")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEMBER_SUSPENDED);

        Member withdrawn = Member.createForSignup("gone@example.com", "name2", "ko");
        setStatus(withdrawn, "WITHDRAWN");
        when(socialAccounts.findByProviderAndProviderUserId("GOOGLE", "google-sub"))
                .thenReturn(Optional.of(MemberSocialAccount.link(withdrawn.getMemberUuid(), "GOOGLE", "google-sub")));
        when(memberRepository.findByMemberUuid(withdrawn.getMemberUuid())).thenReturn(Optional.of(withdrawn));
        assertThatThrownBy(() -> authService.loginWithSocial(
                new com.spark.user.auth.dto.request.AuthSocialLoginRequestDto("GOOGLE", "good-token")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEMBER_WITHDRAWN);
        verify(loginAccessToken, never()).issue(any());
    }

    @Test
    void trustedGoogleEmailSignsUpWithoutProofOrCredential() {
        when(googleIdTokenVerifier.verify("good-token"))
                .thenReturn(new GoogleIdentity("google-sub", "User@Example.com"));
        TermsDocument terms = requiredTerms();
        when(termsService.findCurrentDocuments()).thenReturn(List.of(terms));
        when(socialAccounts.existsByProviderAndProviderUserId("GOOGLE", "google-sub")).thenReturn(false);
        when(memberRepository.existsByEmail("User@Example.com")).thenReturn(false);

        var response = authService.signupWithSocial(new AuthSocialSignupRequestDto(
                "GOOGLE",
                "good-token",
                null,
                null,
                "ko",
                List.of(new TermsAgreementRequestDto(serviceId(), true))));

        assertThat(response.getEmail()).isEqualTo("User@Example.com");
        assertThat(response.getNickname()).isEqualTo("freshname01");
        verify(credentialRepository, never()).saveAndFlush(any());
        verify(socialAccounts).saveAndFlush(any());
        verify(emailVerificationService, never()).requireConsumableSocialSignupProof(any(), any());
        verify(emailVerificationService, never()).consumeSignupProof(any(), any());
    }

    @Test
    void unverifiedEmailStoresProofEmailWithoutCredential() {
        allowSocialProof("user@example.com");
        when(googleIdTokenVerifier.verify("good-token"))
                .thenReturn(new GoogleIdentity("google-sub", "user@example.com", false));
        TermsDocument terms = requiredTerms();
        when(termsService.findCurrentDocuments()).thenReturn(List.of(terms));
        when(socialAccounts.existsByProviderAndProviderUserId("GOOGLE", "google-sub")).thenReturn(false);
        when(memberRepository.existsByEmail("user@example.com")).thenReturn(false);

        var response = authService.signupWithSocial(signupRequest("user@example.com"));

        assertThat(response.getEmail()).isEqualTo("user@example.com");
        verify(credentialRepository, never()).saveAndFlush(any());
        verify(emailVerificationService).requireConsumableSocialSignupProof("user@example.com", "social-token");
    }

    @Test
    void duplicateEmailDoesNotLinkOrSaveCredential() {
        allowSocialProof("user@example.com");
        when(googleIdTokenVerifier.verify("good-token")).thenReturn(new GoogleIdentity("google-sub", "user@example.com"));
        when(socialAccounts.existsByProviderAndProviderUserId("GOOGLE", "google-sub")).thenReturn(false);
        when(memberRepository.existsByEmail("user@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.signupWithSocial(signupRequest("user@example.com")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.DUPLICATE_EMAIL);
        verify(memberRepository, never()).saveAndFlush(any());
        verify(socialAccounts, never()).saveAndFlush(any());
        verify(credentialRepository, never()).saveAndFlush(any());
    }

    @Test
    void repeatedGoogleAccountDoesNotCreateAnotherMember() {
        allowSocialProof("user@example.com");
        when(googleIdTokenVerifier.verify("good-token")).thenReturn(new GoogleIdentity("google-sub", null));
        when(socialAccounts.existsByProviderAndProviderUserId("GOOGLE", "google-sub")).thenReturn(true);

        assertThatThrownBy(() -> authService.signupWithSocial(signupRequest("user@example.com")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.DUPLICATE_SOCIAL_ACCOUNT);
        verify(memberRepository, never()).saveAndFlush(any());
    }

    @Test
    void uniqueSocialConstraintRollsBackDuplicateMember() {
        allowSocialProof("user@example.com");
        when(googleIdTokenVerifier.verify("good-token")).thenReturn(new GoogleIdentity("google-sub", null));
        TermsDocument terms = requiredTerms();
        when(termsService.findCurrentDocuments()).thenReturn(List.of(terms));
        when(socialAccounts.saveAndFlush(any())).thenThrow(
                new DataIntegrityViolationException("Duplicate entry for key 'uk_social_provider_user'"));

        assertThatThrownBy(() -> authService.signupWithSocial(signupRequest("user@example.com")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.DUPLICATE_SOCIAL_ACCOUNT);
        verify(emailVerificationService, never()).consumeSignupProof(any(), any());
    }

    @Test
    void googleVerifiedEmailMustMatchRequestEmail() {
        when(googleIdTokenVerifier.verify("good-token"))
                .thenReturn(new GoogleIdentity("google-sub", "user@example.com"));

        assertThatThrownBy(() -> authService.signupWithSocial(signupRequest("other@example.com")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.GOOGLE_EMAIL_MISMATCH);
        verify(memberRepository, never()).saveAndFlush(any());
        verify(emailVerificationService, never()).requireConsumableSocialSignupProof(any(), any());
    }

    @Test
    void presentedUnverifiedEmailMustMatchProof() {
        allowSocialProof("other@example.com");
        when(googleIdTokenVerifier.verify("good-token"))
                .thenReturn(new GoogleIdentity("google-sub", "user@example.com", false));

        assertThatThrownBy(() -> authService.signupWithSocial(signupRequest("other@example.com")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.GOOGLE_EMAIL_MISMATCH);
        verify(memberRepository, never()).saveAndFlush(any());
    }

    private void allowSocialProof(String email) {
        EmailChallenge proof = EmailChallenge.issue(
                email,
                "SOCIAL_SIGNUP",
                "hash",
                LocalDateTime.of(2026, 12, 6, 12, 0));
        proof.consume(LocalDateTime.of(2026, 12, 6, 11, 50));
        when(emailVerificationService.requireConsumableSocialSignupProof(email, "social-token")).thenReturn(proof);
    }

    private static com.spark.user.auth.dto.request.AuthSocialSignupRequestDto signupRequest(String email) {
        return new com.spark.user.auth.dto.request.AuthSocialSignupRequestDto(
                "GOOGLE",
                "good-token",
                email,
                "social-token",
                "ko",
                List.of(new com.spark.user.auth.dto.request.TermsAgreementRequestDto(serviceId(), true)));
    }

    private static TermsDocument requiredTerms() {
        TermsDocument document = mock(TermsDocument.class);
        when(document.getTermsUuid()).thenReturn(serviceId());
        when(document.getVersionLabel()).thenReturn("2026-01");
        when(document.isRequiredFlag()).thenReturn(true);
        return document;
    }

    private static UUID serviceId() {
        return UUID.fromString("a1000001-0000-4000-8000-000000000001");
    }

    private static void setStatus(Member member, String status) {
        try {
            var field = Member.class.getDeclaredField("status");
            field.setAccessible(true);
            field.set(member, status);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static <T> ObjectProvider<T> providerOf(T value) {
        @SuppressWarnings("unchecked")
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(value);
        return provider;
    }
}
