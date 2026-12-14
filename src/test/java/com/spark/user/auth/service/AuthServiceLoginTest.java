package com.spark.user.auth.service;

import com.spark.user.auth.CurrentMember;
import com.spark.user.auth.LoginAccessToken;
import com.spark.user.auth.dto.request.AuthLoginRequestDto;
import com.spark.user.common.crypto.OneWayHasher;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.email.service.EmailVerificationService;
import com.spark.user.member.entity.Member;
import com.spark.user.member.entity.MemberCredential;
import com.spark.user.member.repository.MemberCredentialRepository;
import com.spark.user.member.repository.MemberRepository;
import com.spark.user.auth.google.GoogleIdTokenVerifier;
import com.spark.user.member.repository.MemberSocialAccountRepository;
import com.spark.user.terms.repository.MemberTermsAgreementRepository;
import com.spark.user.terms.service.TermsService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceLoginTest {

    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final MemberCredentialRepository credentialRepository = mock(MemberCredentialRepository.class);
    private final OneWayHasher hasher = mock(OneWayHasher.class);
    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = service(null);
    }

    @Test
    void acceptsMatchingPasswordForActiveMember() {
        UUID memberUuid = UUID.randomUUID();
        Member member = activeMember(memberUuid);
        when(memberRepository.findByEmail("user@example.com")).thenReturn(Optional.of(member));
        when(credentialRepository.findById(memberUuid))
                .thenReturn(Optional.of(MemberCredential.create(memberUuid, "stored-hash")));
        when(credentialRepository.findByMemberUuidForUpdate(memberUuid))
                .thenReturn(Optional.of(MemberCredential.create(memberUuid, "stored-hash")));
        when(hasher.matches("Password123!", "stored-hash")).thenReturn(true);

        Member authenticated = authService.authenticateEmailLogin(loginRequest(" user@example.com ", "Password123!"));

        assertThat(authenticated).isSameAs(member);
        assertThatThrownBy(() -> authService.login(loginRequest("user@example.com", "Password123!")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("로그인 토큰 발급이 연결되지 않았습니다.");
    }

    @Test
    void rejectsUnknownEmailAndWrongPasswordWithTheSameError() {
        when(memberRepository.findByEmail("missing@example.com")).thenReturn(Optional.empty());
        when(hasher.matches(anyString(), anyString())).thenReturn(false);

        assertThatThrownBy(() -> authService.authenticateEmailLogin(
                loginRequest("missing@example.com", "Password123!")))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_EMAIL_OR_PASSWORD);
        verify(hasher).matches(anyString(), anyString());
        verify(credentialRepository, never()).findById(any());

        UUID memberUuid = UUID.randomUUID();
        Member member = activeMember(memberUuid);
        when(memberRepository.findByEmail("user@example.com")).thenReturn(Optional.of(member));
        when(credentialRepository.findById(memberUuid))
                .thenReturn(Optional.of(MemberCredential.create(memberUuid, "stored-hash")));
        when(hasher.matches("wrong-password", "stored-hash")).thenReturn(false);

        assertThatThrownBy(() -> authService.authenticateEmailLogin(
                loginRequest("user@example.com", "wrong-password")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_EMAIL_OR_PASSWORD);
    }

    @Test
    void rejectsMemberWithoutPasswordCredential() {
        UUID memberUuid = UUID.randomUUID();
        Member member = activeMember(memberUuid);
        when(memberRepository.findByEmail("social@example.com")).thenReturn(Optional.of(member));
        when(credentialRepository.findById(memberUuid)).thenReturn(Optional.empty());
        when(hasher.matches(anyString(), anyString())).thenReturn(false);

        assertThatThrownBy(() -> authService.authenticateEmailLogin(
                loginRequest("social@example.com", "Password123!")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_EMAIL_OR_PASSWORD);
        verify(hasher).matches(anyString(), anyString());
    }

    @Test
    void rejectsSuspendedAndWithdrawnMembersOnlyAfterPasswordMatches() {
        UUID memberUuid = UUID.randomUUID();
        Member member = mock(Member.class);
        when(member.getMemberUuid()).thenReturn(memberUuid);
        when(memberRepository.findByEmail("user@example.com")).thenReturn(Optional.of(member));
        when(credentialRepository.findById(memberUuid))
                .thenReturn(Optional.of(MemberCredential.create(memberUuid, "stored-hash")));
        when(hasher.matches("wrong-password", "stored-hash")).thenReturn(false);
        when(member.isSuspended()).thenReturn(true);

        assertThatThrownBy(() -> authService.authenticateEmailLogin(
                loginRequest("user@example.com", "wrong-password")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_EMAIL_OR_PASSWORD);

        when(hasher.matches("Password123!", "stored-hash")).thenReturn(true);
        assertThatThrownBy(() -> authService.authenticateEmailLogin(
                loginRequest("user@example.com", "Password123!")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEMBER_SUSPENDED);

        when(member.isSuspended()).thenReturn(false);
        when(member.isWithdrawn()).thenReturn(true);
        assertThatThrownBy(() -> authService.authenticateEmailLogin(
                loginRequest("user@example.com", "Password123!")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.MEMBER_WITHDRAWN);
    }

    @Test
    void issuesTokenOnlyAfterPasswordAndStatusPass() {
        UUID memberUuid = UUID.randomUUID();
        Member member = activeMember(memberUuid);
        when(member.getEmail()).thenReturn("user@example.com");
        when(memberRepository.findByEmail("user@example.com")).thenReturn(Optional.of(member));
        when(credentialRepository.findById(memberUuid))
                .thenReturn(Optional.of(MemberCredential.create(memberUuid, "stored-hash")));
        when(credentialRepository.findByMemberUuidForUpdate(memberUuid))
                .thenReturn(Optional.of(MemberCredential.create(memberUuid, "stored-hash")));
        when(hasher.matches("Password123!", "stored-hash")).thenReturn(true);
        LoginAccessToken tokens = mock(LoginAccessToken.class);
        when(tokens.issue(memberUuid)).thenReturn("issued-token");
        AuthService connected = service(tokens);

        IssuedLogin issued = connected.login(loginRequest("user@example.com", "Password123!"));

        assertThat(issued.getAccessToken()).isEqualTo("issued-token");
        assertThat(issued.getProfile().getUserId()).isEqualTo(memberUuid);
        assertThat(issued.getProfile().getEmail()).isEqualTo("user@example.com");
        verify(tokens).issue(memberUuid);

        when(hasher.matches("wrong-password", "stored-hash")).thenReturn(false);
        assertThatThrownBy(() -> connected.login(loginRequest("user@example.com", "wrong-password")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_EMAIL_OR_PASSWORD);
        verify(tokens, times(1)).issue(any());
    }

    @Test
    void rejectsPasswordOverBcryptLimitBeforeLookup() {
        assertThatThrownBy(() -> authService.authenticateEmailLogin(
                loginRequest("user@example.com", "a".repeat(73))))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.PASSWORD_TOO_LONG);
        verify(memberRepository, never()).findByEmail(anyString());
        verify(hasher, never()).matches(anyString(), anyString());
    }

    private AuthService service(LoginAccessToken tokens) {
        return new AuthService(
                providerOf(memberRepository),
                providerOf(credentialRepository),
                providerOf(mock(MemberTermsAgreementRepository.class)),
                mock(EmailVerificationService.class),
                mock(TermsService.class),
                hasher,
                Clock.systemUTC(),
                new SignupNicknameGenerator(() -> "freshname01"),
                providerOf((PlatformTransactionManager) null),
                providerOf(tokens),
                new MemoryLoginSessionStore(Clock.systemUTC(), java.time.Duration.ofDays(14)),
                new CurrentMember(),
                providerOf(mock(MemberSocialAccountRepository.class)),
                mock(GoogleIdTokenVerifier.class));
    }

    private static Member activeMember(UUID memberUuid) {
        Member member = mock(Member.class);
        when(member.getMemberUuid()).thenReturn(memberUuid);
        when(member.isSuspended()).thenReturn(false);
        when(member.isWithdrawn()).thenReturn(false);
        when(member.isActive()).thenReturn(true);
        return member;
    }

    private static AuthLoginRequestDto loginRequest(String email, String password) {
        return new AuthLoginRequestDto(email, password);
    }

    private static <T> ObjectProvider<T> providerOf(T value) {
        @SuppressWarnings("unchecked")
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(value);
        return provider;
    }
}
