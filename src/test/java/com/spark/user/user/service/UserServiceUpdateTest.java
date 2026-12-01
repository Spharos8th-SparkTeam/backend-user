package com.spark.user.user.service;

import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.member.entity.Member;
import com.spark.user.member.repository.MemberRepository;
import com.spark.user.user.dto.request.UserUpdateRequestDto;
import com.spark.user.user.dto.response.UserResponseDto;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserServiceUpdateTest {

    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private UserService userService;
    private Member member;

    @BeforeEach
    void setUp() {
        userService = new UserService(providerOf(memberRepository));
        member = Member.createForSignup("user@example.com", "respark", "ko");
        when(memberRepository.findByMemberUuid(member.getMemberUuid())).thenReturn(Optional.of(member));
        when(memberRepository.saveAndFlush(any(Member.class))).thenAnswer(invocation -> invocation.getArgument(0));
    }

    @Test
    void updatesProvidedFieldsAndKeepsOthers() {
        UserUpdateRequestDto request = new UserUpdateRequestDto("respark_new", null, "en");

        UserResponseDto response = userService.updateUser(member.getMemberUuid(), request);

        assertThat(response.getNickname()).isEqualTo("respark_new");
        assertThat(response.getProfileImageKey()).isNull();
        assertThat(response.getPreferredLanguage()).isEqualTo("en");
        assertThat(response.getEmail()).isEqualTo("user@example.com");
        assertThat(member.getNickname()).isEqualTo("respark_new");
        assertThat(member.getPreferredLanguage()).isEqualTo("en");
        verify(memberRepository).saveAndFlush(member);
    }

    @Test
    void keepsUnchangedFieldsWhenRequestOmitsThem() {
        member.updateProfile(null, "profiles/old.png", null);
        UserUpdateRequestDto request = new UserUpdateRequestDto(null, null, null);

        UserResponseDto response = userService.updateUser(member.getMemberUuid(), request);

        assertThat(response.getNickname()).isEqualTo("respark");
        assertThat(response.getProfileImageKey()).isEqualTo("profiles/old.png");
        assertThat(response.getPreferredLanguage()).isEqualTo("ko");
    }

    @Test
    void rejectsBlankNickname() {
        UserUpdateRequestDto request = new UserUpdateRequestDto("   ", null, null);

        assertThatThrownBy(() -> userService.updateUser(member.getMemberUuid(), request))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.INVALID_INPUT_VALUE);
        verify(memberRepository, never()).saveAndFlush(any());
    }

    @Test
    void mapsDuplicateNicknameConstraint() {
        when(memberRepository.saveAndFlush(any(Member.class))).thenThrow(
                new DataIntegrityViolationException("Duplicate entry for key 'uk_member_nickname'"));

        assertThatThrownBy(() -> userService.updateUser(
                        member.getMemberUuid(),
                        new UserUpdateRequestDto("taken", null, null)))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.DUPLICATE_NICKNAME);
    }

    @Test
    void getUserReturnsStoredProfile() {
        member.updateProfile("stored", "profiles/a.png", "ja");

        UserResponseDto response = userService.getUser(member.getMemberUuid());

        assertThat(response.getUserId()).isEqualTo(member.getMemberUuid());
        assertThat(response.getNickname()).isEqualTo("stored");
        assertThat(response.getProfileImageKey()).isEqualTo("profiles/a.png");
        assertThat(response.getPreferredLanguage()).isEqualTo("ja");
        assertThat(response.getEmail()).isEqualTo("user@example.com");
    }

    @Test
    void missingMemberDoesNotInventClientErrorCode() {
        UUID missing = UUID.fromString("11111111-1111-4111-8111-111111111111");
        when(memberRepository.findByMemberUuid(missing)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> userService.getUser(missing))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> userService.updateUser(missing, new UserUpdateRequestDto("x", null, null)))
                .isInstanceOf(IllegalStateException.class);
    }

    private static <T> ObjectProvider<T> providerOf(T value) {
        @SuppressWarnings("unchecked")
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(value);
        return provider;
    }
}
