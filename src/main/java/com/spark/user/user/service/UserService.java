package com.spark.user.user.service;

import com.spark.user.auth.CurrentMember;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.member.entity.Member;
import com.spark.user.member.repository.MemberRepository;
import com.spark.user.user.dto.request.UserUpdateRequestDto;
import com.spark.user.user.dto.response.MemberSnapshotResponseDto;
import com.spark.user.user.dto.response.UserResponseDto;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class UserService {

    private final CurrentMember currentMember;
    private final ObjectProvider<MemberRepository> memberRepository;

    public UserService(CurrentMember currentMember, ObjectProvider<MemberRepository> memberRepository) {
        this.currentMember = currentMember;
        this.memberRepository = memberRepository;
    }

    @Transactional(readOnly = true)
    public UserResponseDto getUser(UUID userId) {
        currentMember.requireOwnUser(userId);
        return toResponse(requireMember(userId));
    }

    @Transactional(readOnly = true)
    public MemberSnapshotResponseDto getMemberSnapshot(UUID userId) {
        Member member = requireMember(userId);
        return MemberSnapshotResponseDto.builder()
                .userId(member.getMemberUuid())
                .nickname(member.getNickname())
                .email(member.getEmail())
                .build();
    }

    @Transactional
    public UserResponseDto updateUser(UUID userId, UserUpdateRequestDto request) {
        currentMember.requireOwnUser(userId);
        Member member = requireMember(userId);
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

    // 탈퇴 저장은 아직 없다. 호출 전에 본인만 통과시킨다.
    public void deleteUser(UUID userId) {
        currentMember.requireOwnUser(userId);
    }

    private Member requireMember(UUID userId) {
        // 404 코드 대역이 없어, 없는 회원은 클라이언트 오류 번호를 만들지 않는다.
        return members().findByMemberUuid(userId)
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

    private MemberRepository members() {
        MemberRepository repository = memberRepository.getIfAvailable();
        if (repository == null) {
            throw new IllegalStateException("회원 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        }
        return repository;
    }
}
