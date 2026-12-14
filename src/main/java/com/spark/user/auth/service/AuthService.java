package com.spark.user.auth.service;

import com.spark.user.auth.CurrentMember;
import com.spark.user.auth.LoginAccessToken;
import com.spark.user.auth.dto.request.AuthLoginRequestDto;
import com.spark.user.auth.dto.request.AuthPasswordResetRequestDto;
import com.spark.user.auth.dto.request.AuthPasswordUpdateRequestDto;
import com.spark.user.auth.dto.request.AuthSignupRequestDto;
import com.spark.user.auth.dto.request.AuthSocialLoginRequestDto;
import com.spark.user.auth.dto.request.AuthSocialSignupRequestDto;
import com.spark.user.auth.dto.request.TermsAgreementRequestDto;
import com.spark.user.auth.google.GoogleIdTokenVerifier;
import com.spark.user.auth.google.GoogleIdentity;
import com.spark.user.common.crypto.OneWayHasher;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.common.error.SocialSignupRequiredException;
import com.spark.user.email.entity.EmailChallenge;
import com.spark.user.email.service.EmailVerificationService;
import com.spark.user.member.entity.Member;
import com.spark.user.member.entity.MemberCredential;
import com.spark.user.member.entity.MemberSocialAccount;
import com.spark.user.member.repository.MemberCredentialRepository;
import com.spark.user.member.repository.MemberRepository;
import com.spark.user.member.repository.MemberSocialAccountRepository;
import com.spark.user.terms.entity.MemberTermsAgreement;
import com.spark.user.terms.entity.TermsDocument;
import com.spark.user.terms.repository.MemberTermsAgreementRepository;
import com.spark.user.terms.service.TermsService;
import com.spark.user.user.dto.response.UserResponseDto;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Locale;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

@Slf4j
@Service
public class AuthService {

    private static final int BCRYPT_MAX_PASSWORD_BYTES = 72;

    // 자격 증명이 없어도 해시 비교를 한 번 태운다. 저장하지 않는다.
    private static final String UNMATCHED_PASSWORD_HASH =
            "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";

    private static final int SIGNUP_PASSWORD_MIN_LENGTH = 10;

    private static final int SIGNUP_PASSWORD_MAX_LENGTH = 20;

    private static final String SIGNUP_PASSWORD_SPECIALS = "!~-*^";

    static final int MAX_NICKNAME_ATTEMPTS = 5;

    private static final String GOOGLE = "GOOGLE";

    private final ObjectProvider<MemberRepository> memberRepository;
    private final ObjectProvider<MemberCredentialRepository> memberCredentialRepository;
    private final ObjectProvider<MemberTermsAgreementRepository> memberTermsAgreementRepository;
    private final EmailVerificationService emailVerificationService;
    private final TermsService termsService;
    private final OneWayHasher oneWayHasher;
    private final Clock clock;
    private final SignupNicknameGenerator nicknameGenerator;
    private final ObjectProvider<PlatformTransactionManager> transactionManager;
    private final ObjectProvider<LoginAccessToken> loginAccessToken;
    private final LoginSessionStore loginSessionStore;
    private final CurrentMember currentMember;
    private final ObjectProvider<MemberSocialAccountRepository> socialAccounts;
    private final GoogleIdTokenVerifier googleIdTokenVerifier;

    public AuthService(
            ObjectProvider<MemberRepository> memberRepository,
            ObjectProvider<MemberCredentialRepository> memberCredentialRepository,
            ObjectProvider<MemberTermsAgreementRepository> memberTermsAgreementRepository,
            EmailVerificationService emailVerificationService,
            TermsService termsService,
            OneWayHasher oneWayHasher,
            Clock clock,
            SignupNicknameGenerator nicknameGenerator,
            ObjectProvider<PlatformTransactionManager> transactionManager,
            ObjectProvider<LoginAccessToken> loginAccessToken,
            LoginSessionStore loginSessionStore,
            CurrentMember currentMember,
            ObjectProvider<MemberSocialAccountRepository> socialAccounts,
            GoogleIdTokenVerifier googleIdTokenVerifier) {
        this.memberRepository = memberRepository;
        this.memberCredentialRepository = memberCredentialRepository;
        this.memberTermsAgreementRepository = memberTermsAgreementRepository;
        this.emailVerificationService = emailVerificationService;
        this.termsService = termsService;
        this.oneWayHasher = oneWayHasher;
        this.clock = clock;
        this.nicknameGenerator = nicknameGenerator;
        this.transactionManager = transactionManager;
        this.loginAccessToken = loginAccessToken;
        this.loginSessionStore = loginSessionStore;
        this.currentMember = currentMember;
        this.socialAccounts = socialAccounts;
        this.googleIdTokenVerifier = googleIdTokenVerifier;
    }

    public UserResponseDto signup(AuthSignupRequestDto request) {
        rejectPasswordOverBcryptLimit(request.getPassword());
        rejectNewPassword(request.getPassword());
        String email = request.getEmail().trim();
        String passwordHash = oneWayHasher.hash(request.getPassword());
        for (int attempt = 1; attempt <= MAX_NICKNAME_ATTEMPTS; attempt++) {
            String nickname = nicknameGenerator.next();
            if (!acceptableNickname(nickname)) {
                continue;
            }
            try {
                return inNewTransaction(() -> register(request, email, nickname, passwordHash));
            } catch (NicknameCollisionException exception) {
                // 실패한 저장은 그 트랜잭션을 롤백 대상으로 표시한 뒤 끝난다.
            }
        }
        log.error("회원가입 닉네임 생성에 실패했습니다. attempts={}", MAX_NICKNAME_ATTEMPTS);
        throw new IllegalStateException("닉네임을 생성하지 못했습니다.");
    }

    private UserResponseDto register(
            AuthSignupRequestDto request,
            String email,
            String nickname,
            String passwordHash) {
        // 증표 잠금과 member_uuid 연결은 이 가입 트랜잭션 안에서 끝난다.
        EmailChallenge proof = emailVerificationService.requireConsumableSignupProof(
                email,
                request.getVerificationToken());
        String verifiedEmail = proof.getEmail();
        if (members().existsByEmail(verifiedEmail)) {
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
        Member member = Member.createForSignup(verifiedEmail, nickname, request.getPreferredLanguage());
        member.markEmailVerified(proof.getConsumedAt());
        List<MemberTermsAgreement> agreements = agreementsFor(member.getMemberUuid(), request.getAgreements());
        try {
            members().saveAndFlush(member);
            credentials().saveAndFlush(MemberCredential.create(member.getMemberUuid(), passwordHash));
            for (MemberTermsAgreement agreement : agreements) {
                agreementRepository().saveAndFlush(agreement);
            }
            emailVerificationService.consumeSignupProof(proof, member.getMemberUuid());
        } catch (DataIntegrityViolationException exception) {
            // 닉네임 UNIQUE 실패는 이 트랜잭션을 롤백 대상으로 표시한다. 재시도는 호출부의 새 트랜잭션에서 한다.
            throw mapDuplicate(exception);
        }
        log.info("회원가입 완료. memberUuid={}", member.getMemberUuid());
        // 가입 201은 계정만 반환한다. 토큰은 프론트가 로그인을 한 번 호출한 200의 Authorization에서 받는다.
        return toResponse(member);
    }

    private <T> T inNewTransaction(Supplier<T> action) {
        PlatformTransactionManager manager = transactionManager.getIfAvailable();
        if (manager == null) {
            return action.get();
        }
        TransactionTemplate template = newTransaction();
        return template.execute(status -> action.get());
    }

    private void inNewTransaction(Runnable action) {
        PlatformTransactionManager manager = transactionManager.getIfAvailable();
        if (manager == null) {
            action.run();
            return;
        }
        newTransaction().executeWithoutResult(status -> action.run());
    }

    private TransactionTemplate newTransaction() {
        TransactionTemplate template = new TransactionTemplate(transactionManager.getIfAvailable());
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template;
    }

    private <T> T inReadTransaction(Supplier<T> action) {
        PlatformTransactionManager manager = transactionManager.getIfAvailable();
        if (manager == null) {
            return action.get();
        }
        TransactionTemplate template = new TransactionTemplate(manager);
        template.setReadOnly(true);
        template.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return template.execute(status -> action.get());
    }

    private static boolean acceptableNickname(String nickname) {
        return nickname != null && !nickname.isBlank() && nickname.length() <= SignupNicknameGenerator.MAX_LENGTH;
    }

    @Transactional(readOnly = true)
    public Member authenticateEmailLogin(AuthLoginRequestDto request) {
        return verifiedEmailLogin(request).member();
    }

    // 발급기가 없으면 성공 프로필을 만들지 않는다. 토큰 원문은 응답 DTO와 로그에 넣지 않는다.
    public IssuedLogin login(AuthLoginRequestDto request) {
        EmailLoginSnapshot snapshot = verifiedEmailLogin(request);
        IssuedLogin issued = inNewTransaction(() -> confirmCredentialAndIssue(snapshot));
        log.info("이메일 로그인 완료. memberUuid={}", snapshot.member().getMemberUuid());
        return issued;
    }

    // BCrypt는 잠금 밖에서 한다. 대조에 쓴 해시는 그 뒤에 잠근 자격증명과 비교한다.
    private EmailLoginSnapshot verifiedEmailLogin(AuthLoginRequestDto request) {
        rejectPasswordOverBcryptLimit(request.getPassword());
        String email = request.getEmail().trim();
        EmailLoginSnapshot snapshot = inReadTransaction(() -> loadEmailLogin(email));
        boolean passwordMatches = oneWayHasher.matches(request.getPassword(), snapshot.passwordHash());
        if (snapshot.member() == null || !snapshot.credentialPresent() || !passwordMatches) {
            throw new BusinessException(ErrorCode.INVALID_EMAIL_OR_PASSWORD);
        }
        if (snapshot.member().isSuspended()) {
            throw new BusinessException(ErrorCode.MEMBER_SUSPENDED);
        }
        if (snapshot.member().isWithdrawn()) {
            throw new BusinessException(ErrorCode.MEMBER_WITHDRAWN);
        }
        if (!snapshot.member().isActive()) {
            throw new IllegalStateException("로그인할 수 없는 회원 상태입니다.");
        }
        return snapshot;
    }

    private EmailLoginSnapshot loadEmailLogin(String email) {
        Optional<Member> found = members().findByEmail(email);
        if (found.isEmpty()) {
            return new EmailLoginSnapshot(null, UNMATCHED_PASSWORD_HASH, false);
        }
        Optional<MemberCredential> credential = credentials().findById(found.get().getMemberUuid());
        if (credential.isEmpty()) {
            return new EmailLoginSnapshot(found.get(), UNMATCHED_PASSWORD_HASH, false);
        }
        return new EmailLoginSnapshot(found.get(), credential.get().getPasswordHash(), true);
    }

    // 비밀번호 변경이 먼저 커밋됐으면 세션을 열지 않는다. 잠금을 풀기 전에 세션 행을 넣는다.
    private IssuedLogin confirmCredentialAndIssue(EmailLoginSnapshot snapshot) {
        MemberCredential credential = credentials()
                .findByMemberUuidForUpdate(snapshot.member().getMemberUuid())
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_EMAIL_OR_PASSWORD));
        if (!snapshot.passwordHash().equals(credential.getPasswordHash())) {
            throw new BusinessException(ErrorCode.INVALID_EMAIL_OR_PASSWORD);
        }
        return issueLogin(snapshot.member());
    }

    public UserResponseDto signupWithSocial(AuthSocialSignupRequestDto request) {
        GoogleIdentity identity = verifiedGoogle(request.getProvider(), request.getIdToken());
        for (int attempt = 1; attempt <= MAX_NICKNAME_ATTEMPTS; attempt++) {
            String nickname = nicknameGenerator.next();
            if (!acceptableNickname(nickname)) {
                continue;
            }
            try {
                return inNewTransaction(() -> registerSocial(request, identity, nickname));
            } catch (NicknameCollisionException exception) {
                // 실패한 저장은 그 트랜잭션을 롤백 대상으로 표시한 뒤 끝난다.
            }
        }
        log.error("소셜 회원가입 닉네임 생성에 실패했습니다. attempts={}", MAX_NICKNAME_ATTEMPTS);
        throw new IllegalStateException("닉네임을 생성하지 못했습니다.");
    }

    @Transactional
    public IssuedLogin loginWithSocial(AuthSocialLoginRequestDto request) {
        GoogleIdentity identity = verifiedGoogle(request.getProvider(), request.getIdToken());
        MemberSocialAccount account = socialAccountRepository()
                .findByProviderAndProviderUserId(GOOGLE, identity.getSubject())
                .orElse(null);
        if (account == null) {
            throw SocialSignupRequiredException.from(identity);
        }
        Member member = members().findByMemberUuid(account.getMemberUuid())
                .orElseThrow(() -> new IllegalStateException("소셜 연결의 회원을 찾을 수 없습니다."));
        if (member.isSuspended()) {
            throw new BusinessException(ErrorCode.MEMBER_SUSPENDED);
        }
        if (member.isWithdrawn()) {
            throw new BusinessException(ErrorCode.MEMBER_WITHDRAWN);
        }
        if (!member.isActive()) {
            throw new IllegalStateException("로그인할 수 없는 회원 상태입니다.");
        }
        IssuedLogin issued = issueLogin(member);
        log.info("소셜 로그인 완료. memberUuid={}", member.getMemberUuid());
        return issued;
    }

    private UserResponseDto registerSocial(
            AuthSocialSignupRequestDto request,
            GoogleIdentity identity,
            String nickname) {
        if (identity.isEmailTrusted()) {
            return registerTrustedSocial(request, identity, nickname);
        }
        return registerVerifiedSocial(request, identity, nickname);
    }

    // 신뢰된 Google 이메일은 토큰을 다시 검증한 주소만 저장한다. ReSpark 인증번호는 받지 않는다.
    private UserResponseDto registerTrustedSocial(
            AuthSocialSignupRequestDto request,
            GoogleIdentity identity,
            String nickname) {
        String storedEmail = identity.getEmail();
        rejectMismatchedGoogleEmail(storedEmail, request.getEmail());
        return saveSocialMember(request, identity, nickname, storedEmail, LocalDateTime.now(), null);
    }

    // 이메일이 없거나 자체 확인이 필요하면 SOCIAL_SIGNUP 증표가 확인한 주소를 저장한다.
    private UserResponseDto registerVerifiedSocial(
            AuthSocialSignupRequestDto request,
            GoogleIdentity identity,
            String nickname) {
        if (request.getEmail() == null || request.getEmail().isBlank()) {
            throw new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED);
        }
        EmailChallenge proof = emailVerificationService.requireConsumableSocialSignupProof(
                request.getEmail().trim(),
                request.getVerificationToken());
        String storedEmail = proof.getEmail();
        rejectMismatchedGoogleEmail(identity.getEmail(), storedEmail);
        return saveSocialMember(request, identity, nickname, storedEmail, proof.getConsumedAt(), proof);
    }

    private UserResponseDto saveSocialMember(
            AuthSocialSignupRequestDto request,
            GoogleIdentity identity,
            String nickname,
            String storedEmail,
            LocalDateTime emailVerifiedAt,
            EmailChallenge proof) {
        if (socialAccountRepository().existsByProviderAndProviderUserId(GOOGLE, identity.getSubject())) {
            throw new BusinessException(ErrorCode.DUPLICATE_SOCIAL_ACCOUNT);
        }
        if (members().existsByEmail(storedEmail)) {
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
        Member member = Member.createForSignup(storedEmail, nickname, request.getPreferredLanguage());
        member.markEmailVerified(emailVerifiedAt);
        List<MemberTermsAgreement> agreements = agreementsFor(member.getMemberUuid(), request.getAgreements());
        try {
            members().saveAndFlush(member);
            socialAccountRepository().saveAndFlush(
                    MemberSocialAccount.link(member.getMemberUuid(), GOOGLE, identity.getSubject()));
            for (MemberTermsAgreement agreement : agreements) {
                agreementRepository().saveAndFlush(agreement);
            }
            if (proof != null) {
                emailVerificationService.consumeSignupProof(proof, member.getMemberUuid());
            }
        } catch (DataIntegrityViolationException exception) {
            throw mapDuplicate(exception);
        }
        log.info("소셜 회원가입 완료. memberUuid={}", member.getMemberUuid());
        return toResponse(member);
    }

    private GoogleIdentity verifiedGoogle(String provider, String idToken) {
        if (!GOOGLE.equals(provider)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        return googleIdTokenVerifier.verify(idToken);
    }

    private IssuedLogin issueLogin(Member member) {
        String accessToken = issueAccessToken(member.getMemberUuid());
        String refreshToken = loginSessionStore.open(member.getMemberUuid());
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new IllegalStateException("로그인 토큰 발급이 연결되지 않았습니다.");
        }
        return new IssuedLogin(toResponse(member), accessToken, refreshToken);
    }

    // 재사용 폐기는 저장소 트랜잭션이 커밋된 뒤에만 401로 던진다.
    // 액세스 토큰 발급 실패는 그 트랜잭션 안에서 나므로 이전 리프레시 토큰 소진이 롤백된다.
    public IssuedLogin refresh(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) {
            throw new BusinessException(ErrorCode.LOGIN_TOKEN_INVALID);
        }
        RefreshRotation rotation = loginSessionStore.rotate(refreshToken, this::issueAccessToken);
        if (!rotation.issued()) {
            throw new BusinessException(rotation.getErrorCode());
        }
        log.info("로그인 세션 갱신 완료. memberUuid={}", rotation.getMember().getMemberUuid());
        return new IssuedLogin(
                toResponse(rotation.getMember()),
                rotation.getAccessToken(),
                rotation.getRefreshToken());
    }

    private String issueAccessToken(UUID memberUuid) {
        LoginAccessToken accessToken = loginAccessToken.getIfAvailable();
        if (accessToken == null) {
            throw new IllegalStateException("로그인 토큰 발급이 연결되지 않았습니다.");
        }
        String token = accessToken.issue(memberUuid);
        if (token == null || token.isBlank()) {
            throw new IllegalStateException("로그인 토큰 발급이 연결되지 않았습니다.");
        }
        return token;
    }

    private static void rejectMismatchedGoogleEmail(String googleEmail, String requestedEmail) {
        if (googleEmail == null || requestedEmail == null || requestedEmail.isBlank()) {
            return;
        }
        if (!normalizeEmail(googleEmail).equals(normalizeEmail(requestedEmail))) {
            throw new BusinessException(ErrorCode.GOOGLE_EMAIL_MISMATCH);
        }
    }

    private static String normalizeEmail(String email) {
        return email.trim().toLowerCase(Locale.ROOT);
    }

    public void logout(String refreshToken) {
        UUID memberUuid = loginSessionStore.logout(refreshToken);
        if (memberUuid != null) {
            log.info("현재 로그인 세션 로그아웃. memberUuid={}", memberUuid);
        }
    }

    // 로그인 없이 PASSWORD_RESET 증표만 확인한다. 성공한 증표는 다시 쓰지 못한다.
    public void resetPassword(AuthPasswordResetRequestDto request) {
        rejectMissingProof(request.getVerificationToken());
        rejectPasswordOverBcryptLimit(request.getPassword());
        rejectNewPassword(request.getPassword());
        String email = request.getEmail().trim();
        String newHash = oneWayHasher.hash(request.getPassword());
        inNewTransaction(() -> replacePassword(
                email,
                "PASSWORD_RESET",
                request.getVerificationToken(),
                newHash,
                null));
    }

    // 로그인한 본인의 현재 비밀번호와 PASSWORD_CHANGE 증표를 둘 다 확인한다.
    public void updatePassword(AuthPasswordUpdateRequestDto request) {
        rejectMissingProof(request.getVerificationToken());
        rejectPasswordOverBcryptLimit(request.getCurrentPassword());
        rejectPasswordOverBcryptLimit(request.getPassword());
        rejectNewPassword(request.getPassword());
        UUID memberUuid = currentMember.requireMemberUuid();
        inNewTransaction(() -> {
            preparePasswordChange(memberUuid, request.getVerificationToken());
            return null;
        });
        String verifiedHash = credentials().findById(memberUuid)
                .map(MemberCredential::getPasswordHash)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_EMAIL_OR_PASSWORD));
        if (!oneWayHasher.matches(request.getCurrentPassword(), verifiedHash)) {
            throw new BusinessException(ErrorCode.INVALID_EMAIL_OR_PASSWORD);
        }
        String newHash = oneWayHasher.hash(request.getPassword());
        inNewTransaction(() -> replacePassword(
                null,
                "PASSWORD_CHANGE",
                request.getVerificationToken(),
                newHash,
                new PasswordChange(memberUuid, verifiedHash)));
    }

    // 증표 오류와 정지·탈퇴는 현재 비밀번호 대조보다 먼저 반환한다.
    private void preparePasswordChange(UUID memberUuid, String verificationToken) {
        Member member = members().findByMemberUuid(memberUuid)
                .orElseThrow(() -> new IllegalStateException("회원 원장을 찾을 수 없습니다."));
        rejectInactive(member);
        emailVerificationService.requireConsumableProof(member.getEmail(), "PASSWORD_CHANGE", verificationToken);
    }

    private void replacePassword(
            String email,
            String purpose,
            String verificationToken,
            String newPasswordHash,
            PasswordChange passwordChange) {
        Member member;
        EmailChallenge proof;
        if (passwordChange == null) {
            proof = emailVerificationService.requireConsumableProof(email.trim(), purpose, verificationToken);
            member = requirePublicResetMember(members().findByEmail(proof.getEmail()));
        } else {
            member = members().findByMemberUuid(passwordChange.memberUuid())
                    .orElseThrow(() -> new IllegalStateException("회원 원장을 찾을 수 없습니다."));
            rejectInactive(member);
            proof = emailVerificationService.requireConsumableProof(
                    member.getEmail(),
                    purpose,
                    verificationToken);
        }
        MemberCredential credential = credentials().findByMemberUuidForUpdate(member.getMemberUuid())
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_EMAIL_OR_PASSWORD));
        if (passwordChange != null && !passwordChange.verifiedHash().equals(credential.getPasswordHash())) {
            throw new BusinessException(ErrorCode.INVALID_EMAIL_OR_PASSWORD);
        }
        credential.replacePassword(newPasswordHash, LocalDateTime.now(clock));
        credentials().saveAndFlush(credential);
        loginSessionStore.revokeAll(member.getMemberUuid());
        emailVerificationService.consumeSignupProof(proof, member.getMemberUuid());
        log.info("비밀번호 저장 완료. memberUuid={}, purpose={}", member.getMemberUuid(), purpose);
    }

    // 공개 재설정은 계정 유무와 정지·탈퇴를 같은 응답으로 돌려 상태를 구분하지 않는다.
    private Member requirePublicResetMember(Optional<Member> found) {
        Member member = found.orElseThrow(() -> new BusinessException(ErrorCode.INVALID_EMAIL_OR_PASSWORD));
        if (!member.isActive()) {
            throw new BusinessException(ErrorCode.INVALID_EMAIL_OR_PASSWORD);
        }
        return member;
    }

    // 로그인과 로그인한 변경은 정지·탈퇴를 그대로 구분한다.
    private static void rejectInactive(Member member) {
        if (member.isSuspended()) {
            throw new BusinessException(ErrorCode.MEMBER_SUSPENDED);
        }
        if (member.isWithdrawn()) {
            throw new BusinessException(ErrorCode.MEMBER_WITHDRAWN);
        }
        if (!member.isActive()) {
            throw new IllegalStateException("비밀번호를 바꿀 수 없는 회원 상태입니다.");
        }
    }

    private record PasswordChange(UUID memberUuid, String verifiedHash) {
    }

    private record EmailLoginSnapshot(Member member, String passwordHash, boolean credentialPresent) {
    }

    // 증표가 없으면 저장 트랜잭션을 열지 않는다.
    private static void rejectMissingProof(String verificationToken) {
        if (verificationToken == null || verificationToken.isBlank()) {
            throw new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED);
        }
    }

    // 72바이트 입력 한도를 초과하면 해싱 전에 요청 오류로 처리한다.
    private static void rejectPasswordOverBcryptLimit(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_PASSWORD_BYTES) {
            throw new BusinessException(ErrorCode.PASSWORD_TOO_LONG);
        }
    }

    // 가입·재설정·변경의 새 비밀번호만 검사한다. 로그인과 현재 비밀번호는 해시 대조만 한다.
    private static void rejectNewPassword(String password) {
        if (password.length() < SIGNUP_PASSWORD_MIN_LENGTH || password.length() > SIGNUP_PASSWORD_MAX_LENGTH) {
            throw new BusinessException(ErrorCode.INVALID_SIGNUP_PASSWORD);
        }
        boolean digit = false;
        boolean upper = false;
        boolean lower = false;
        boolean special = false;
        for (int index = 0; index < password.length(); index++) {
            char character = password.charAt(index);
            if (character >= '0' && character <= '9') {
                digit = true;
            } else if (character >= 'A' && character <= 'Z') {
                upper = true;
            } else if (character >= 'a' && character <= 'z') {
                lower = true;
            } else if (SIGNUP_PASSWORD_SPECIALS.indexOf(character) >= 0) {
                special = true;
            } else {
                throw new BusinessException(ErrorCode.INVALID_SIGNUP_PASSWORD);
            }
        }
        int kinds = 0;
        if (digit) {
            kinds++;
        }
        if (upper) {
            kinds++;
        }
        if (lower) {
            kinds++;
        }
        if (special) {
            kinds++;
        }
        if (kinds < 3) {
            throw new BusinessException(ErrorCode.INVALID_SIGNUP_PASSWORD);
        }
    }

    private List<MemberTermsAgreement> agreementsFor(
            UUID memberUuid,
            List<TermsAgreementRequestDto> requests) {
        List<TermsDocument> current = termsService.findCurrentDocuments();
        Map<UUID, TermsDocument> documentsById = new HashMap<>();
        for (TermsDocument document : current) {
            documentsById.put(document.getTermsUuid(), document);
        }
        Set<UUID> seen = new HashSet<>();
        List<MemberTermsAgreement> agreements = new ArrayList<>();
        for (TermsAgreementRequestDto request : requests) {
            if (!seen.add(request.getTermsId())) {
                throw new BusinessException(ErrorCode.DUPLICATE_TERMS_AGREEMENT);
            }
            TermsDocument document = documentsById.get(request.getTermsId());
            if (document == null) {
                throw new BusinessException(ErrorCode.UNKNOWN_TERMS);
            }
            agreements.add(MemberTermsAgreement.create(
                    memberUuid,
                    document.getTermsUuid(),
                    document.getVersionLabel(),
                    request.getAgreed()));
        }
        for (TermsDocument document : current) {
            if (!document.isRequiredFlag()) {
                continue;
            }
            boolean agreed = false;
            for (TermsAgreementRequestDto request : requests) {
                if (document.getTermsUuid().equals(request.getTermsId()) && Boolean.TRUE.equals(request.getAgreed())) {
                    agreed = true;
                }
            }
            if (!agreed) {
                throw new BusinessException(ErrorCode.REQUIRED_TERMS_NOT_AGREED);
            }
        }
        return agreements;
    }

    private RuntimeException mapDuplicate(DataIntegrityViolationException exception) {
        String message = exception.getMostSpecificCause().getMessage();
        String lowered = message == null ? "" : message.toLowerCase(Locale.ROOT);
        if (lowered.contains("uk_member_email")) {
            return new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
        if (lowered.contains("uk_member_nickname")) {
            return new NicknameCollisionException();
        }
        if (lowered.contains("uk_social_provider_user")) {
            return new BusinessException(ErrorCode.DUPLICATE_SOCIAL_ACCOUNT);
        }
        return exception;
    }

    private UserResponseDto toResponse(Member member) {
        return UserResponseDto.builder()
                .userId(member.getMemberUuid())
                .email(member.getEmail())
                .nickname(member.getNickname())
                .profileImageKey(member.getProfileImageKey())
                .preferredLanguage(member.getPreferredLanguage())
                .status(member.getStatus())
                .emailVerifiedAt(member.getEmailVerifiedAt())
                .build();
    }

    private MemberRepository members() {
        MemberRepository repository = memberRepository.getIfAvailable();
        if (repository == null) {
            throw new IllegalStateException("회원 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        }
        return repository;
    }

    private MemberSocialAccountRepository socialAccountRepository() {
        MemberSocialAccountRepository repository = socialAccounts.getIfAvailable();
        if (repository == null) {
            throw new IllegalStateException("소셜 계정 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        }
        return repository;
    }

    private MemberCredentialRepository credentials() {
        MemberCredentialRepository repository = memberCredentialRepository.getIfAvailable();
        if (repository == null) {
            throw new IllegalStateException("비밀번호 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        }
        return repository;
    }

    private static final class NicknameCollisionException extends RuntimeException {
    }

    private MemberTermsAgreementRepository agreementRepository() {
        MemberTermsAgreementRepository repository = memberTermsAgreementRepository.getIfAvailable();
        if (repository == null) {
            throw new IllegalStateException("약관 동의 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        }
        return repository;
    }
}
