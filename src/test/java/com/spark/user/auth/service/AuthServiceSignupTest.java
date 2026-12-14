package com.spark.user.auth.service;

import com.spark.user.auth.CurrentMember;
import com.spark.user.auth.LoginAccessToken;
import com.spark.user.auth.dto.request.AuthLoginRequestDto;
import com.spark.user.auth.dto.request.AuthPasswordResetRequestDto;
import com.spark.user.auth.dto.request.AuthPasswordUpdateRequestDto;
import com.spark.user.auth.dto.request.AuthSignupRequestDto;
import com.spark.user.auth.dto.request.TermsAgreementRequestDto;
import com.spark.user.common.crypto.OneWayHasher;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.email.entity.EmailChallenge;
import com.spark.user.email.service.EmailVerificationService;
import com.spark.user.member.entity.Member;
import com.spark.user.member.repository.MemberCredentialRepository;
import com.spark.user.member.repository.MemberRepository;
import com.spark.user.auth.google.GoogleIdTokenVerifier;
import com.spark.user.member.repository.MemberSocialAccountRepository;
import com.spark.user.terms.entity.TermsDocument;
import com.spark.user.terms.repository.MemberTermsAgreementRepository;
import com.spark.user.terms.service.TermsService;
import com.spark.user.user.dto.response.UserResponseDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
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
        authService = authService(new SignupNicknameGenerator(() -> "freshname01"), providerOf(null));
        when(memberRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(credentialRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(agreementRepository.saveAndFlush(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(hasher.hash(any())).thenReturn("hash");
    }

    @Test
    void rejectsUtf8PasswordOver72BytesBeforeHashing() {
        assertThat("a".repeat(73).getBytes(StandardCharsets.UTF_8)).hasSizeGreaterThan(72);
        assertThat("가".repeat(25).getBytes(StandardCharsets.UTF_8)).hasSizeGreaterThan(72);
        assertRejectedBeforeHash("a".repeat(73), ErrorCode.PASSWORD_TOO_LONG);
        assertRejectedBeforeHash("가".repeat(25), ErrorCode.PASSWORD_TOO_LONG);
        verify(hasher, never()).hash(any());
        verify(memberRepository, never()).saveAndFlush(any());
    }

    @Test
    void rejectsSignupPasswordPolicyBeforeHash() {
        assertRejectedBeforeHash("Abcdef12!", ErrorCode.INVALID_SIGNUP_PASSWORD);
        assertRejectedBeforeHash("Abcdefghij1234567890A", ErrorCode.INVALID_SIGNUP_PASSWORD);
        assertRejectedBeforeHash("abcdefghij", ErrorCode.INVALID_SIGNUP_PASSWORD);
        assertRejectedBeforeHash("Abcdefghij", ErrorCode.INVALID_SIGNUP_PASSWORD);
        assertRejectedBeforeHash("Abcdef123@", ErrorCode.INVALID_SIGNUP_PASSWORD);
        assertRejectedBeforeHash("Abcdef123 ", ErrorCode.INVALID_SIGNUP_PASSWORD);
        assertRejectedBeforeHash("Abcdef12가", ErrorCode.INVALID_SIGNUP_PASSWORD);
        assertThat("a".repeat(72).getBytes(StandardCharsets.UTF_8)).hasSize(72);
        assertThat("가".repeat(24).getBytes(StandardCharsets.UTF_8)).hasSize(72);
        assertRejectedBeforeHash("a".repeat(72), ErrorCode.INVALID_SIGNUP_PASSWORD);
        assertRejectedBeforeHash("가".repeat(24), ErrorCode.INVALID_SIGNUP_PASSWORD);
        verify(hasher, never()).hash(any());
        verify(emailVerificationService, never()).requireConsumableSignupProof(any(), any());
        verify(memberRepository, never()).saveAndFlush(any());
    }

    @Test
    void acceptsSignupPasswordBoundariesBeforeSave() {
        when(emailVerificationService.requireConsumableSignupProof(any(), any()))
                .thenThrow(new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED));
        List<String> passwords = List.of(
                "Abcdef123!",
                "Abcdefghij1234567890",
                "Abcdefgh12",
                "Abcd1234!~",
                "Abcd1234-*",
                "Abcd1234^!");
        for (String password : passwords) {
            assertThat(password).hasSizeBetween(10, 20);
            AuthSignupRequestDto request = signupRequest(List.of(agreed(serviceId())));
            request.setPassword(password);
            assertThatThrownBy(() -> authService.signup(request))
                    .extracting("errorCode")
                    .isEqualTo(ErrorCode.EMAIL_NOT_VERIFIED);
        }
        verify(hasher, times(passwords.size())).hash(any());
        verify(memberRepository, never()).saveAndFlush(any());
    }

    @Test
    void newPasswordPolicySkipsLoginAndCurrentPassword() {
        // 로그인과 현재 비밀번호는 4013으로 거절하지 않는다. 새 비밀번호만 거절한다.
        assertThatThrownBy(() -> authService.login(new AuthLoginRequestDto("user@example.com", "short")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_EMAIL_OR_PASSWORD);
        assertThatThrownBy(() -> authService.resetPassword(
                        new AuthPasswordResetRequestDto("user@example.com", "token", "short")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_SIGNUP_PASSWORD);
        assertThatThrownBy(() -> authService.updatePassword(
                        new AuthPasswordUpdateRequestDto("short", "NewPassword1!", "token")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.LOGIN_REQUIRED);
        assertThatThrownBy(() -> authService.updatePassword(
                        new AuthPasswordUpdateRequestDto("Password123!", "short", "token")))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_SIGNUP_PASSWORD);
        verify(hasher, never()).hash(any());
        verify(emailVerificationService, never()).requireConsumableProof(any(), any(), any());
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
    void blocksDuplicateEmailWithoutSaving() {
        allowProof();
        TermsDocument serviceTerms = document(serviceId(), "SERVICE", true);
        when(termsService.findCurrentDocuments()).thenReturn(List.of(serviceTerms));
        when(memberRepository.existsByEmail("user@example.com")).thenReturn(true);

        assertThatThrownBy(() -> authService.signup(signupRequest(List.of(agreed(serviceId())))))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.DUPLICATE_EMAIL);
        verify(memberRepository, never()).saveAndFlush(any());
    }

    @Test
    void duplicateEmailConstraintDoesNotRetryNickname() {
        AttemptTransactionManager transactions = new AttemptTransactionManager();
        authService = authService(new SignupNicknameGenerator(() -> "freshname01"), providerOf(transactions));
        allowProof();
        TermsDocument serviceTerms = document(serviceId(), "SERVICE", true);
        when(termsService.findCurrentDocuments()).thenReturn(List.of(serviceTerms));
        when(memberRepository.saveAndFlush(any())).thenAnswer(invocation -> {
            transactions.recordMemberSave();
            throw new DataIntegrityViolationException("Duplicate entry for key 'uk_member_email'");
        });

        assertThatThrownBy(() -> authService.signup(signupRequest(List.of(agreed(serviceId())))))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.DUPLICATE_EMAIL);
        assertThat(transactions.events()).containsExactly("begin", "save", "rollback");
        verify(credentialRepository, never()).saveAndFlush(any());
    }

    @Test
    void retriesNicknameCollisionInNewTransaction() {
        AttemptTransactionManager transactions = new AttemptTransactionManager();
        Queue<String> nicknames = new ArrayDeque<>(List.of("taken-name", "freshname01"));
        authService = authService(new SignupNicknameGenerator(nicknames::remove), providerOf(transactions));
        allowProof();
        TermsDocument serviceTerms = document(serviceId(), "SERVICE", true);
        when(termsService.findCurrentDocuments()).thenReturn(List.of(serviceTerms));
        when(memberRepository.saveAndFlush(any())).thenAnswer(invocation -> {
            transactions.recordMemberSave();
            Member member = invocation.getArgument(0);
            if ("taken-name".equals(member.getNickname())) {
                throw new DataIntegrityViolationException("Duplicate entry for key 'uk_member_nickname'");
            }
            return member;
        });

        UserResponseDto response = authService.signup(signupRequest(List.of(agreed(serviceId()))));

        assertThat(response.getNickname()).isEqualTo("freshname01");
        assertThat(transactions.events()).containsExactly("begin", "save", "rollback", "begin", "save", "commit");
        verify(hasher, times(1)).hash(any());
        verify(credentialRepository, times(1)).saveAndFlush(any());
    }

    @Test
    void skipsNicknameLongerThanColumnBeforeSave() {
        Queue<String> nicknames = new ArrayDeque<>(List.of("n".repeat(31), "freshname01"));
        authService = authService(new SignupNicknameGenerator(nicknames::remove), providerOf(null));
        EmailChallenge proof = allowProof();
        TermsDocument serviceTerms = document(serviceId(), "SERVICE", true);
        when(termsService.findCurrentDocuments()).thenReturn(List.of(serviceTerms));

        UserResponseDto response = authService.signup(signupRequest(List.of(agreed(serviceId()))));

        assertThat(response.getNickname()).isEqualTo("freshname01");
        verify(memberRepository, times(1)).saveAndFlush(any());
        verify(emailVerificationService).consumeSignupProof(proof, response.getUserId());
    }

    @Test
    void stopsAfterLimitedNicknameCollisions() {
        AttemptTransactionManager transactions = new AttemptTransactionManager();
        authService = authService(new SignupNicknameGenerator(() -> "taken-name"), providerOf(transactions));
        allowProof();
        TermsDocument serviceTerms = document(serviceId(), "SERVICE", true);
        when(termsService.findCurrentDocuments()).thenReturn(List.of(serviceTerms));
        when(memberRepository.saveAndFlush(any())).thenAnswer(invocation -> {
            transactions.recordMemberSave();
            throw new DataIntegrityViolationException("Duplicate entry for key 'uk_member_nickname'");
        });

        assertThatThrownBy(() -> authService.signup(signupRequest(List.of(agreed(serviceId())))))
                .isInstanceOf(IllegalStateException.class);
        assertThat(transactions.events()).hasSize(AuthService.MAX_NICKNAME_ATTEMPTS * 3);
        assertThat(transactions.events()).doesNotContain("commit");
        verify(credentialRepository, never()).saveAndFlush(any());
    }

    @Test
    void generatedNicknameFitsColumn() {
        SignupNicknameGenerator generator = new SignupNicknameGenerator();
        for (int index = 0; index < 20; index++) {
            String nickname = generator.next();
            assertThat(nickname).hasSize(SignupNicknameGenerator.GENERATED_LENGTH);
            assertThat(nickname).matches("[a-z0-9]+");
            assertThat(nickname.length()).isLessThanOrEqualTo(SignupNicknameGenerator.MAX_LENGTH);
        }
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
        assertThat(response.getNickname()).isEqualTo("freshname01");
        assertThat(response.getEmailVerifiedAt()).isEqualTo(proof.getConsumedAt());
        assertThat(response.getStatus()).isEqualTo("ACTIVE");
        org.mockito.ArgumentCaptor<Member> memberCaptor = org.mockito.ArgumentCaptor.forClass(Member.class);
        verify(memberRepository).saveAndFlush(memberCaptor.capture());
        assertThat(memberCaptor.getValue().getNickname()).isEqualTo(response.getNickname());
        assertThat(memberCaptor.getValue().getEmail()).isEqualTo(proof.getEmail());
        verify(memberRepository).existsByEmail(proof.getEmail());
        verify(credentialRepository).saveAndFlush(any());
        verify(agreementRepository, org.mockito.Mockito.times(2)).saveAndFlush(any());
        verify(emailVerificationService).consumeSignupProof(proof, response.getUserId());
    }

    @Test
    void storesVerifiedChallengeAddress() {
        EmailChallenge proof = EmailChallenge.issue(
                "User@Example.com",
                "SIGNUP",
                "hash",
                LocalDateTime.of(2026, 11, 29, 10, 10));
        proof.consume(LocalDateTime.of(2026, 11, 29, 10, 1));
        when(emailVerificationService.requireConsumableSignupProof("User@Example.com", "verification-token"))
                .thenReturn(proof);
        TermsDocument serviceTerms = document(serviceId(), "SERVICE", true);
        when(termsService.findCurrentDocuments()).thenReturn(List.of(serviceTerms));

        AuthSignupRequestDto request = new AuthSignupRequestDto(
                " User@Example.com ",
                "verification-token",
                "Password123!",
                "ko",
                List.of(agreed(serviceId())));
        UserResponseDto response = authService.signup(request);

        assertThat(response.getEmail()).isEqualTo("User@Example.com");
        org.mockito.ArgumentCaptor<Member> memberCaptor = org.mockito.ArgumentCaptor.forClass(Member.class);
        verify(memberRepository).existsByEmail("User@Example.com");
        verify(memberRepository).saveAndFlush(memberCaptor.capture());
        assertThat(memberCaptor.getValue().getEmail()).isEqualTo("User@Example.com");
        verify(emailVerificationService).consumeSignupProof(proof, response.getUserId());
    }

    private void assertRejectedBeforeHash(String password, ErrorCode errorCode) {
        AuthSignupRequestDto request = signupRequest(List.of(agreed(serviceId())));
        request.setPassword(password);
        assertThatThrownBy(() -> authService.signup(request))
                .extracting("errorCode")
                .isEqualTo(errorCode);
    }

    private AuthService authService(
            SignupNicknameGenerator nicknameGenerator,
            ObjectProvider<PlatformTransactionManager> transactionManager) {
        return new AuthService(
                providerOf(memberRepository),
                providerOf(credentialRepository),
                providerOf(agreementRepository),
                emailVerificationService,
                termsService,
                hasher,
                Clock.systemUTC(),
                nicknameGenerator,
                transactionManager,
                providerOf((LoginAccessToken) null),
                new MemoryLoginSessionStore(Clock.systemUTC(), java.time.Duration.ofDays(14)),
                new CurrentMember(),
                providerOf(mock(MemberSocialAccountRepository.class)),
                mock(GoogleIdTokenVerifier.class));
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
                "Password123!",
                "ko",
                agreements);
    }

    private static final class AttemptTransactionManager implements PlatformTransactionManager {

        private final List<String> events = new ArrayList<>();

        private SimpleTransactionStatus active;

        private int savesInTransaction;

        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            if (active != null) {
                throw new IllegalStateException("previous transaction is still open");
            }
            events.add("begin");
            savesInTransaction = 0;
            active = new SimpleTransactionStatus();
            return active;
        }

        @Override
        public void commit(TransactionStatus status) {
            if (status.isRollbackOnly()) {
                throw new IllegalStateException("commit of rollback-only transaction");
            }
            events.add("commit");
            active = null;
        }

        @Override
        public void rollback(TransactionStatus status) {
            events.add("rollback");
            active = null;
        }

        void recordMemberSave() {
            if (active != null && active.isRollbackOnly()) {
                throw new IllegalStateException("save continued in rollback-only transaction");
            }
            savesInTransaction++;
            events.add("save");
            if (savesInTransaction > 1) {
                throw new IllegalStateException("second member save in the same transaction");
            }
        }

        List<String> events() {
            return events;
        }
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
