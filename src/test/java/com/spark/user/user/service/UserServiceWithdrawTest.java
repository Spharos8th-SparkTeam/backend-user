package com.spark.user.user.service;

import com.spark.user.auth.CurrentMember;
import com.spark.user.auth.service.LoginSessionStore;
import com.spark.user.auth.google.GoogleIdTokenVerifier;
import com.spark.user.auth.google.GoogleIdentity;
import com.spark.user.common.crypto.BCryptOneWayHasher;
import com.spark.user.common.crypto.OneWayHasher;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.email.entity.EmailChallenge;
import com.spark.user.email.service.EmailVerificationService;
import com.spark.user.member.entity.Member;
import com.spark.user.member.entity.MemberCredential;
import com.spark.user.member.entity.MemberSocialAccount;
import com.spark.user.member.repository.MemberCredentialRepository;
import com.spark.user.member.repository.MemberRepository;
import com.spark.user.member.repository.MemberSocialAccountRepository;
import com.spark.user.user.dto.request.UserWithdrawRequestDto;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserServiceWithdrawTest {

    private static final String EMAIL = "user@example.com";
    private static final String PASSWORD = "Password123!";

    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final MemberCredentialRepository credentialRepository = mock(MemberCredentialRepository.class);
    private final MemberSocialAccountRepository socialAccounts = mock(MemberSocialAccountRepository.class);
    private final GoogleIdTokenVerifier googleIdTokenVerifier = mock(GoogleIdTokenVerifier.class);
    private final EmailVerificationService emailVerificationService = mock(EmailVerificationService.class);
    private final LoginSessionStore loginSessionStore = mock(LoginSessionStore.class);
    private final OneWayHasher hasher = new BCryptOneWayHasher();
    private UserService userService;
    private Member member;
    private MemberCredential credential;

    @BeforeEach
    void setUp() {
        member = Member.createForSignup(EMAIL, "respark", "ko");
        credential = MemberCredential.create(member.getMemberUuid(), hasher.hash(PASSWORD));
        when(memberRepository.findByMemberUuid(member.getMemberUuid())).thenReturn(Optional.of(member));
        when(memberRepository.findByMemberUuidForUpdate(member.getMemberUuid())).thenReturn(Optional.of(member));
        when(memberRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(credentialRepository.findById(member.getMemberUuid())).thenReturn(Optional.of(credential));
        userService = new UserService(
                new CurrentMember(providerOf(memberRepository)),
                providerOf(memberRepository),
                providerOf(credentialRepository),
                providerOf(socialAccounts),
                googleIdTokenVerifier,
                emailVerificationService,
                hasher,
                Clock.systemUTC(),
                loginSessionStore);
        authenticate(member.getMemberUuid());
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void wrongProofDoesNotWithdraw() {
        when(emailVerificationService.requireConsumableProof(EMAIL, "WITHDRAW", "wrong-token"))
                .thenThrow(new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED));

        assertThatThrownBy(() -> userService.deleteUser(
                member.getMemberUuid(),
                new UserWithdrawRequestDto(PASSWORD, "wrong-token")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);

        assertThat(member.getStatus()).isEqualTo("ACTIVE");
        assertThat(member.getWithdrawnAt()).isNull();
        verify(emailVerificationService, never()).consumeSignupProof(any(), any());
        verify(loginSessionStore, never()).revokeAll(any());
        verify(memberRepository, never()).saveAndFlush(any());
        assertThat(userService.getUser(member.getMemberUuid()).getStatus()).isEqualTo("ACTIVE");
    }

    @Test
    void wrongPasswordKeepsProofAndAccount() {
        EmailChallenge proof = proof();
        when(emailVerificationService.requireConsumableProof(EMAIL, "WITHDRAW", "good-token"))
                .thenReturn(proof);

        assertThatThrownBy(() -> userService.deleteUser(
                member.getMemberUuid(),
                new UserWithdrawRequestDto("wrong-password", "good-token")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_EMAIL_OR_PASSWORD);

        assertThat(member.getStatus()).isEqualTo("ACTIVE");
        verify(emailVerificationService, never()).consumeSignupProof(any(), any());
        verify(loginSessionStore, never()).revokeAll(any());
        assertThat(hasher.matches(PASSWORD, credential.getPasswordHash())).isTrue();
    }

    @Test
    void withdrawMarksStatusAndBlocksProtectedRead() {
        EmailChallenge proof = proof();
        when(emailVerificationService.requireConsumableProof(EMAIL, "WITHDRAW", "good-token"))
                .thenReturn(proof);

        userService.deleteUser(member.getMemberUuid(), new UserWithdrawRequestDto(PASSWORD, "good-token"));

        assertThat(member.getStatus()).isEqualTo("WITHDRAWN");
        assertThat(member.getWithdrawnAt()).isNotNull();
        InOrder order = inOrder(memberRepository, emailVerificationService);
        order.verify(memberRepository).findByMemberUuidForUpdate(member.getMemberUuid());
        order.verify(memberRepository).saveAndFlush(member);
        order.verify(emailVerificationService).consumeSignupProof(proof, member.getMemberUuid());
        verify(loginSessionStore).revokeAll(member.getMemberUuid());
        verify(memberRepository, never()).findByMemberUuid(any());
        assertThatThrownBy(() -> userService.getUser(member.getMemberUuid()))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEMBER_WITHDRAWN);
        assertThat(hasher.matches(PASSWORD, credential.getPasswordHash())).isTrue();
    }

    @Test
    void socialOnlyWithdrawsWithWithdrawProofAndMatchingGoogleSubject() {
        withoutCredential();
        linkGoogle("google-sub");
        EmailChallenge proof = proof();
        when(emailVerificationService.requireConsumableProof(EMAIL, "WITHDRAW", "good-token"))
                .thenReturn(proof);
        when(googleIdTokenVerifier.verify("example-google-id-token"))
                .thenReturn(new GoogleIdentity("google-sub", EMAIL, true));

        userService.deleteUser(
                member.getMemberUuid(),
                new UserWithdrawRequestDto(null, "good-token", "example-google-id-token"));

        assertThat(member.getStatus()).isEqualTo("WITHDRAWN");
        assertThat(member.getWithdrawnAt()).isNotNull();
        verify(emailVerificationService).consumeSignupProof(proof, member.getMemberUuid());
        verify(loginSessionStore).revokeAll(member.getMemberUuid());
        verify(memberRepository).saveAndFlush(member);
    }

    @Test
    void socialOnlyPasswordWithoutGoogleTokenDoesNotWithdraw() {
        withoutCredential();
        EmailChallenge proof = proof();
        when(emailVerificationService.requireConsumableProof(EMAIL, "WITHDRAW", "good-token"))
                .thenReturn(proof);

        assertThatThrownBy(() -> userService.deleteUser(
                member.getMemberUuid(),
                new UserWithdrawRequestDto(PASSWORD, "good-token")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_EMAIL_OR_PASSWORD);

        assertThat(member.getStatus()).isEqualTo("ACTIVE");
        assertThat(member.getWithdrawnAt()).isNull();
        verify(googleIdTokenVerifier, never()).verify(any());
        verify(emailVerificationService, never()).consumeSignupProof(any(), any());
        verify(memberRepository, never()).saveAndFlush(any());
    }

    @Test
    void wrongGoogleTokenOrSubjectKeepsSocialAccount() {
        withoutCredential();
        linkGoogle("google-sub");
        when(emailVerificationService.requireConsumableProof(EMAIL, "WITHDRAW", "good-token"))
                .thenReturn(proof());
        when(googleIdTokenVerifier.verify("bad-google-token"))
                .thenThrow(new BusinessException(ErrorCode.INVALID_GOOGLE_ID_TOKEN));
        when(googleIdTokenVerifier.verify("other-google-token"))
                .thenReturn(new GoogleIdentity("other-sub", EMAIL, true));

        assertThatThrownBy(() -> userService.deleteUser(
                member.getMemberUuid(),
                new UserWithdrawRequestDto(null, "good-token", "bad-google-token")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_GOOGLE_ID_TOKEN);
        assertThatThrownBy(() -> userService.deleteUser(
                member.getMemberUuid(),
                new UserWithdrawRequestDto(null, "good-token", "other-google-token")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_GOOGLE_ID_TOKEN);

        assertThat(member.getStatus()).isEqualTo("ACTIVE");
        assertThat(member.getWithdrawnAt()).isNull();
        verify(emailVerificationService, never()).consumeSignupProof(any(), any());
        verify(memberRepository, never()).saveAndFlush(any());
        assertThat(userService.getUser(member.getMemberUuid()).getStatus()).isEqualTo("ACTIVE");
    }

    private void withoutCredential() {
        when(credentialRepository.findById(member.getMemberUuid())).thenReturn(Optional.empty());
    }

    private void linkGoogle(String subject) {
        when(socialAccounts.findByMemberUuidAndProvider(member.getMemberUuid(), "GOOGLE"))
                .thenReturn(Optional.of(MemberSocialAccount.link(member.getMemberUuid(), "GOOGLE", subject)));
    }

    private static EmailChallenge proof() {
        EmailChallenge proof = EmailChallenge.issue(
                EMAIL,
                "WITHDRAW",
                "hash",
                LocalDateTime.of(2026, 12, 6, 12, 0));
        proof.consume(LocalDateTime.of(2026, 12, 6, 11, 50));
        return proof;
    }

    private static void authenticate(java.util.UUID memberUuid) {
        Jwt jwt = Jwt.withTokenValue("test-token")
                .header("alg", "none")
                .subject(memberUuid.toString())
                .build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    private static <T> ObjectProvider<T> providerOf(T value) {
        @SuppressWarnings("unchecked")
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(value);
        return provider;
    }
}
