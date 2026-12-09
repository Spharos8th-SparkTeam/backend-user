package com.spark.user.auth;

import com.spark.user.auth.google.GoogleIdTokenVerifier;
import com.spark.user.common.crypto.OneWayHasher;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.email.service.EmailVerificationService;
import com.spark.user.member.entity.Member;
import com.spark.user.member.repository.MemberCredentialRepository;
import com.spark.user.member.repository.MemberRepository;
import com.spark.user.member.repository.MemberSocialAccountRepository;
import com.spark.user.user.dto.request.UserUpdateRequestDto;
import com.spark.user.user.dto.response.UserResponseDto;
import com.spark.user.user.service.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserServiceAccessTest {

    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private final CurrentMember currentMember = new CurrentMember();
    private final UserService userService = new UserService(
            currentMember,
            providerOf(memberRepository),
            providerOf(mock(MemberCredentialRepository.class)),
            providerOf(mock(MemberSocialAccountRepository.class)),
            mock(GoogleIdTokenVerifier.class),
            mock(EmailVerificationService.class),
            mock(OneWayHasher.class),
            Clock.systemUTC());

    @AfterEach
    void clearAuthentication() {
        currentMember.clear();
    }

    @Test
    void requiresAuthenticatedMemberBeforeLookup() {
        assertThatThrownBy(() -> userService.getUser(UUID.randomUUID()))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.LOGIN_REQUIRED);
        verify(memberRepository, never()).findByMemberUuid(any());
    }

    @Test
    void rejectsExpiredLoginBeforeLookup() {
        currentMember.fail(ErrorCode.LOGIN_EXPIRED);

        assertThatThrownBy(() -> userService.getUser(UUID.randomUUID()))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.LOGIN_EXPIRED);
        verify(memberRepository, never()).findByMemberUuid(any());
    }

    @Test
    void rejectsOtherMemberWithoutLoadingThatProfile() {
        UUID authenticatedMemberUuid = UUID.randomUUID();
        currentMember.succeed(authenticatedMemberUuid);

        assertThatThrownBy(() -> userService.getUser(UUID.randomUUID()))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.OTHER_MEMBER_PROFILE);
        verify(memberRepository, never()).findByMemberUuid(any());
    }

    @Test
    void returnsStoredProfileWhenPathMatchesAuthenticatedMember() {
        Member member = Member.createForSignup("user@example.com", "respark", "ko");
        currentMember.succeed(member.getMemberUuid());
        when(memberRepository.findByMemberUuid(member.getMemberUuid())).thenReturn(Optional.of(member));

        UserResponseDto response = userService.getUser(member.getMemberUuid());

        assertThat(response.getUserId()).isEqualTo(member.getMemberUuid());
        assertThat(response.getEmail()).isEqualTo("user@example.com");
        assertThat(response.getNickname()).isEqualTo("respark");
        assertThat(response.getStatus()).isEqualTo("ACTIVE");
    }

    @Test
    void rejectsOtherMemberUpdateAndWithdrawalWithoutSaving() {
        UUID authenticatedMemberUuid = UUID.randomUUID();
        currentMember.succeed(authenticatedMemberUuid);
        UUID otherMemberUuid = UUID.randomUUID();

        assertThatThrownBy(() -> userService.updateUser(otherMemberUuid, new UserUpdateRequestDto()))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.OTHER_MEMBER_PROFILE);
        assertThatThrownBy(() -> userService.deleteUser(otherMemberUuid, null))
                .extracting("errorCode")
                .isEqualTo(ErrorCode.OTHER_MEMBER_PROFILE);
        verify(memberRepository, never()).findByMemberUuid(any());
        verify(memberRepository, never()).findByMemberUuidForUpdate(any());
    }

    private static <T> ObjectProvider<T> providerOf(T value) {
        @SuppressWarnings("unchecked")
        ObjectProvider<T> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(value);
        return provider;
    }
}
