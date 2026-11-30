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
import com.spark.user.common.crypto.OneWayHasher;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.email.entity.EmailChallenge;
import com.spark.user.email.service.EmailVerificationService;
import com.spark.user.member.entity.Member;
import com.spark.user.member.entity.MemberCredential;
import com.spark.user.member.repository.MemberCredentialRepository;
import com.spark.user.member.repository.MemberRepository;
import com.spark.user.terms.entity.MemberTermsAgreement;
import com.spark.user.terms.entity.TermsDocument;
import com.spark.user.terms.repository.MemberTermsAgreementRepository;
import com.spark.user.terms.service.TermsService;
import com.spark.user.user.dto.response.UserResponseDto;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
public class AuthService {

    private static final int BCRYPT_MAX_PASSWORD_BYTES = 72;

    // 자격 증명이 없어도 해시 비교를 한 번 태운다. 저장하지 않는다.
    private static final String UNMATCHED_PASSWORD_HASH =
            "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";

    private final ObjectProvider<MemberRepository> memberRepository;
    private final ObjectProvider<MemberCredentialRepository> memberCredentialRepository;
    private final ObjectProvider<MemberTermsAgreementRepository> memberTermsAgreementRepository;
    private final EmailVerificationService emailVerificationService;
    private final TermsService termsService;
    private final OneWayHasher oneWayHasher;
    private final ObjectProvider<LoginAccessToken> loginAccessToken;
    private final CurrentMember currentMember;

    public AuthService(
            ObjectProvider<MemberRepository> memberRepository,
            ObjectProvider<MemberCredentialRepository> memberCredentialRepository,
            ObjectProvider<MemberTermsAgreementRepository> memberTermsAgreementRepository,
            EmailVerificationService emailVerificationService,
            TermsService termsService,
            OneWayHasher oneWayHasher,
            ObjectProvider<LoginAccessToken> loginAccessToken,
            CurrentMember currentMember) {
        this.memberRepository = memberRepository;
        this.memberCredentialRepository = memberCredentialRepository;
        this.memberTermsAgreementRepository = memberTermsAgreementRepository;
        this.emailVerificationService = emailVerificationService;
        this.termsService = termsService;
        this.oneWayHasher = oneWayHasher;
        this.loginAccessToken = loginAccessToken;
        this.currentMember = currentMember;
    }

    @Transactional
    public UserResponseDto signup(AuthSignupRequestDto request) {
        rejectPasswordOverBcryptLimit(request.getPassword());
        String email = request.getEmail().trim();
        String nickname = request.getNickname().trim();
        // 증표 잠금과 member_uuid 연결은 이 가입 트랜잭션 안에서 끝난다.
        EmailChallenge proof = emailVerificationService.requireConsumableSignupProof(
                email,
                request.getVerificationToken());
        if (members().existsByEmail(email)) {
            throw new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
        if (members().existsByNickname(nickname)) {
            throw new BusinessException(ErrorCode.DUPLICATE_NICKNAME);
        }
        Member member = Member.createForSignup(email, nickname, request.getPreferredLanguage());
        member.markEmailVerified(proof.getConsumedAt());
        List<MemberTermsAgreement> agreements = agreementsFor(member.getMemberUuid(), request.getAgreements());
        try {
            members().saveAndFlush(member);
            credentials().saveAndFlush(MemberCredential.create(
                    member.getMemberUuid(),
                    oneWayHasher.hash(request.getPassword())));
            for (MemberTermsAgreement agreement : agreements) {
                agreementRepository().saveAndFlush(agreement);
            }
            emailVerificationService.consumeSignupProof(proof, member.getMemberUuid());
        } catch (DataIntegrityViolationException exception) {
            throw mapDuplicate(exception);
        }
        log.info("회원가입 완료. memberUuid={}", member.getMemberUuid());
        // 가입 직후 자동 로그인은 저장이 끝난 뒤 login과 같이 issue하고, AuthController.signup에서 deliver한다.
        return toResponse(member);
    }

    @Transactional(readOnly = true)
    public Member authenticateEmailLogin(AuthLoginRequestDto request) {
        rejectPasswordOverBcryptLimit(request.getPassword());
        String email = request.getEmail().trim();
        Optional<Member> found = members().findByEmail(email);
        Optional<MemberCredential> credential = found.flatMap(
                member -> credentials().findById(member.getMemberUuid()));
        String passwordHash = credential.map(MemberCredential::getPasswordHash).orElse(UNMATCHED_PASSWORD_HASH);
        boolean passwordMatches = oneWayHasher.matches(request.getPassword(), passwordHash);
        if (found.isEmpty() || credential.isEmpty() || !passwordMatches) {
            throw new BusinessException(ErrorCode.INVALID_EMAIL_OR_PASSWORD);
        }
        Member member = found.get();
        if (member.isSuspended()) {
            throw new BusinessException(ErrorCode.MEMBER_SUSPENDED);
        }
        if (member.isWithdrawn()) {
            throw new BusinessException(ErrorCode.MEMBER_WITHDRAWN);
        }
        if (!member.isActive()) {
            throw new IllegalStateException("로그인할 수 없는 회원 상태입니다.");
        }
        return member;
    }

    // 발급기가 없으면 성공 프로필을 만들지 않는다. 토큰 원문은 응답 DTO와 로그에 넣지 않는다.
    @Transactional(readOnly = true)
    public IssuedLogin login(AuthLoginRequestDto request) {
        Member member = authenticateEmailLogin(request);
        LoginAccessToken accessToken = loginAccessToken.getIfAvailable();
        if (accessToken == null) {
            throw new IllegalStateException("로그인 토큰 발급이 연결되지 않았습니다.");
        }
        String token = accessToken.issue(member.getMemberUuid());
        if (token == null || token.isBlank()) {
            throw new IllegalStateException("로그인 토큰 발급이 연결되지 않았습니다.");
        }
        log.info("이메일 로그인 완료. memberUuid={}", member.getMemberUuid());
        return new IssuedLogin(toResponse(member), token);
    }

    // TODO: 소셜 회원 가입 구현. 공급자 증표가 생기기 전에는 로그인 없이 열지 않는다.
    public UserResponseDto signupWithSocial(AuthSocialSignupRequestDto request) {
        currentMember.requireMemberUuid();
        return UserResponseDto.builder()
                .userId(UUID.randomUUID())
                .email(request.getEmail())
                .nickname(request.getNickname())
                .preferredLanguage(request.getPreferredLanguage())
                .status("ACTIVE")
                .build();
    }

    // TODO: 소셜 로그인 구현. 공급자 증표가 생기기 전에는 로그인 없이 열지 않는다.
    public UserResponseDto loginWithSocial(AuthSocialLoginRequestDto request) {
        currentMember.requireMemberUuid();
        return UserResponseDto.builder()
                .userId(UUID.randomUUID())
                .status("ACTIVE")
                .build();
    }

    // TODO: 로그아웃 구현
    public void logout() {
    }

    // TODO: 비밀번호 재설정 구현. 재설정 증표가 생기기 전에는 공개 범위를 열지 않는다.
    public void resetPassword(AuthPasswordResetRequestDto request) {
        currentMember.requireMemberUuid();
    }

    // TODO: 비밀번호 변경 구현. 변경 전에는 로그인만 확인한다.
    public void updatePassword(AuthPasswordUpdateRequestDto request) {
        currentMember.requireMemberUuid();
    }

    // 72바이트 입력 한도를 초과하면 해싱 전에 요청 오류로 처리한다.
    private static void rejectPasswordOverBcryptLimit(String password) {
        if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_PASSWORD_BYTES) {
            throw new BusinessException(ErrorCode.PASSWORD_TOO_LONG);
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
        if (message != null && message.contains("uk_member_email")) {
            return new BusinessException(ErrorCode.DUPLICATE_EMAIL);
        }
        if (message != null && message.contains("uk_member_nickname")) {
            return new BusinessException(ErrorCode.DUPLICATE_NICKNAME);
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

    private MemberCredentialRepository credentials() {
        MemberCredentialRepository repository = memberCredentialRepository.getIfAvailable();
        if (repository == null) {
            throw new IllegalStateException("비밀번호 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        }
        return repository;
    }

    private MemberTermsAgreementRepository agreementRepository() {
        MemberTermsAgreementRepository repository = memberTermsAgreementRepository.getIfAvailable();
        if (repository == null) {
            throw new IllegalStateException("약관 동의 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        }
        return repository;
    }
}
