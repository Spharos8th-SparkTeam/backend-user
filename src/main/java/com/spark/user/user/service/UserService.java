package com.spark.user.user.service;

import com.spark.user.auth.CurrentMember;
import com.spark.user.common.crypto.OneWayHasher;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.email.entity.EmailChallenge;
import com.spark.user.email.service.EmailVerificationService;
import com.spark.user.member.entity.Member;
import com.spark.user.member.entity.MemberCredential;
import com.spark.user.member.repository.MemberCredentialRepository;
import com.spark.user.member.repository.MemberRepository;
import com.spark.user.user.dto.request.UserUpdateRequestDto;
import com.spark.user.user.dto.request.UserWithdrawRequestDto;
import com.spark.user.user.dto.response.PublicProfileResponseDto;
import com.spark.user.user.dto.response.UserResponseDto;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
public class UserService {

    private static final int BCRYPT_MAX_PASSWORD_BYTES = 72;

    private final CurrentMember currentMember;
    private final ObjectProvider<MemberRepository> memberRepository;
    private final ObjectProvider<MemberCredentialRepository> memberCredentialRepository;
    private final EmailVerificationService emailVerificationService;
    private final OneWayHasher oneWayHasher;
    private final Clock clock;

    public UserService(
            CurrentMember currentMember,
            ObjectProvider<MemberRepository> memberRepository,
            ObjectProvider<MemberCredentialRepository> memberCredentialRepository,
            EmailVerificationService emailVerificationService,
            OneWayHasher oneWayHasher,
            Clock clock) {
        this.currentMember = currentMember;
        this.memberRepository = memberRepository;
        this.memberCredentialRepository = memberCredentialRepository;
        this.emailVerificationService = emailVerificationService;
        this.oneWayHasher = oneWayHasher;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public UserResponseDto getUser(UUID userId) {
        currentMember.requireOwnUser(userId);
        return toResponse(requireMember(userId));
    }

    // 방문자 조회라 로그인 회원을 확인하지 않는다. 정지와 탈퇴는 없는 회원과 같은 404다.
    @Transactional(readOnly = true)
    public PublicProfileResponseDto getPublicProfile(UUID userId) {
        Member member = members().findByMemberUuid(userId)
                .filter(Member::isActive)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        return PublicProfileResponseDto.builder()
                .userId(member.getMemberUuid())
                .nickname(member.getNickname())
                .profileImageKey(member.getProfileImageKey())
                .build();
    }

    @Transactional
    public UserResponseDto updateUser(UUID userId, UserUpdateRequestDto request) {
        currentMember.requireOwnAuthenticatedUser(userId);
        Member member = requireMemberForUpdate(userId);
        rejectWithdrawn(member);
        member.updateProfile(
                normalizeNickname(request.getNickname()),
                request.getProfileImageKey(),
                request.getPreferredLanguage());
        try {
            members().saveAndFlush(member);
        } catch (DataIntegrityViolationException exception) {
            throw mapDuplicate(exception);
        }
        return toResponse(member);
    }

    // 거래·결제·채팅 데이터 삭제와 보관 범위는 합의 전이다. 회원 상태만 탈퇴로 바꾼다.
    @Transactional
    public void deleteUser(UUID userId, UserWithdrawRequestDto request) {
        currentMember.requireOwnAuthenticatedUser(userId);
        if (request == null || request.getVerificationToken() == null || request.getVerificationToken().isBlank()) {
            throw new BusinessException(ErrorCode.EMAIL_NOT_VERIFIED);
        }
        rejectPasswordOverBcryptLimit(request.getCurrentPassword());
        Member member = requireMemberForUpdate(userId);
        rejectInactive(member);
        EmailChallenge proof = emailVerificationService.requireConsumableProof(
                member.getEmail(),
                "WITHDRAW",
                request.getVerificationToken());
        MemberCredential credential = credentials().findById(member.getMemberUuid())
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_EMAIL_OR_PASSWORD));
        if (!oneWayHasher.matches(request.getCurrentPassword(), credential.getPasswordHash())) {
            throw new BusinessException(ErrorCode.INVALID_EMAIL_OR_PASSWORD);
        }
        member.withdraw(LocalDateTime.now(clock));
        members().saveAndFlush(member);
        emailVerificationService.consumeSignupProof(proof, member.getMemberUuid());
    }

    private Member requireMember(UUID userId) {
        // 404 코드 대역이 없어, 없는 회원은 클라이언트 오류 번호를 만들지 않는다.
        return members().findByMemberUuid(userId)
                .orElseThrow(() -> new IllegalStateException("회원 원장을 찾을 수 없습니다."));
    }

    // 프로필 수정과 탈퇴의 첫 회원 조회다. 잠금 전에 읽으면 탈퇴 시각을 덮어쓸 수 있다.
    private Member requireMemberForUpdate(UUID userId) {
        return members().findByMemberUuidForUpdate(userId)
                .orElseThrow(() -> new IllegalStateException("회원 원장을 찾을 수 없습니다."));
    }

    private static String normalizeNickname(String nickname) {
        if (nickname == null) {
            return null;
        }
        String trimmed = nickname.trim();
        if (trimmed.isEmpty()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        return trimmed;
    }

    private static RuntimeException mapDuplicate(DataIntegrityViolationException exception) {
        String message = exception.getMostSpecificCause().getMessage();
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

    private static void rejectWithdrawn(Member member) {
        if (member.isWithdrawn()) {
            throw new BusinessException(ErrorCode.MEMBER_WITHDRAWN);
        }
    }

    private static void rejectInactive(Member member) {
        if (member.isSuspended()) {
            throw new BusinessException(ErrorCode.MEMBER_SUSPENDED);
        }
        if (member.isWithdrawn()) {
            throw new BusinessException(ErrorCode.MEMBER_WITHDRAWN);
        }
        if (!member.isActive()) {
            throw new IllegalStateException("탈퇴할 수 없는 회원 상태입니다.");
        }
    }

    private static void rejectPasswordOverBcryptLimit(String password) {
        if (password == null || password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_PASSWORD_BYTES) {
            throw new BusinessException(ErrorCode.PASSWORD_TOO_LONG);
        }
    }

    private MemberCredentialRepository credentials() {
        MemberCredentialRepository repository = memberCredentialRepository.getIfAvailable();
        if (repository == null) {
            throw new IllegalStateException("비밀번호 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        }
        return repository;
    }

    private MemberRepository members() {
        MemberRepository repository = memberRepository.getIfAvailable();
        if (repository == null) {
            throw new IllegalStateException("회원 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        }
        return repository;
    }
}
