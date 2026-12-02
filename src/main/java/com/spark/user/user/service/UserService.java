package com.spark.user.user.service;

import com.spark.user.auth.CurrentMember;
import com.spark.user.member.entity.Member;
import com.spark.user.member.repository.MemberRepository;
import com.spark.user.user.dto.request.UserUpdateRequestDto;
import com.spark.user.user.dto.response.UserResponseDto;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class UserService {

    private final CurrentMember currentMember;
    private final ObjectProvider<MemberRepository> memberRepository;

    public UserService(CurrentMember currentMember, ObjectProvider<MemberRepository> memberRepository) {
        this.currentMember = currentMember;
        this.memberRepository = memberRepository;
    }

    public UserResponseDto getUser(UUID userId) {
        currentMember.requireOwnUser(userId);
        // 404 코드 대역이 없어, 없는 회원은 클라이언트 오류 번호를 만들지 않는다.
        Member member = members().findByMemberUuid(userId)
                .orElseThrow(() -> new IllegalStateException("회원 원장을 찾을 수 없습니다."));
        return toResponse(member);
    }

    // TODO: 회원 수정 구현. 저장 전에는 본인 경로만 통과한다.
    public UserResponseDto updateUser(UUID userId, UserUpdateRequestDto request) {
        currentMember.requireOwnUser(userId);
        return UserResponseDto.builder()
                .userId(userId)
                .nickname(request.getNickname())
                .profileImageKey(request.getProfileImageKey())
                .preferredLanguage(request.getPreferredLanguage())
                .build();
    }

    // TODO: 회원 탈퇴 구현. 삭제 전에는 본인 경로만 통과한다.
    public void deleteUser(UUID userId) {
        currentMember.requireOwnUser(userId);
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
