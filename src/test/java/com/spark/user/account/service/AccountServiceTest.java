package com.spark.user.account.service;

import com.spark.user.account.AccountNumberCipher;
import com.spark.user.account.dto.request.AccountCreateRequestDto;
import com.spark.user.account.dto.response.AccountResponseDto;
import com.spark.user.account.entity.PayoutAccount;
import com.spark.user.account.repository.PayoutAccountRepository;
import com.spark.user.auth.CurrentMember;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.member.entity.Member;
import com.spark.user.member.repository.MemberRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AccountServiceTest {

    private static final String ACCOUNT_NUMBER = "123-456-7890";

    private final PayoutAccountRepository accountRepository = mock(PayoutAccountRepository.class);
    private final MemberRepository memberRepository = mock(MemberRepository.class);
    private AccountService accountService;
    private Member member;

    @BeforeEach
    void setUp() {
        accountService = new AccountService(
                new CurrentMember(),
                new AccountNumberCipher(new MockEnvironment()
                        .withProperty(AccountNumberCipher.KEY, Base64.getEncoder().encodeToString(new byte[32]))
                        .withProperty(AccountNumberCipher.KEY_ID, "local-test")),
                providerOf(accountRepository),
                providerOf(memberRepository));
        member = Member.createForSignup("account-owner@example.com", "owner", "ko");
        when(memberRepository.findByMemberUuid(member.getMemberUuid())).thenReturn(Optional.of(member));
        when(memberRepository.findByMemberUuidForUpdate(member.getMemberUuid())).thenReturn(Optional.of(member));
        when(accountRepository.saveAndFlush(any(PayoutAccount.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(accountRepository.saveAllAndFlush(anyList()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(accountRepository.findByMemberUuidAndDefaultAccountTrueAndDeletedAtIsNull(member.getMemberUuid()))
                .thenReturn(List.of());
        authenticate(member.getMemberUuid());
    }

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void createLocksMemberBeforeSavingCipher() {
        AccountResponseDto response = accountService.createAccount(member.getMemberUuid(), request(true));

        assertThat(response.getAccountId()).isNotNull();
        assertThat(response.getHolderName()).isEqualTo("홍길동");
        assertThat(response.getDefaultAccount()).isTrue();
        InOrder order = inOrder(memberRepository, accountRepository);
        order.verify(memberRepository).findByMemberUuidForUpdate(member.getMemberUuid());
        order.verify(accountRepository).saveAndFlush(any(PayoutAccount.class));
        verify(memberRepository, never()).findByMemberUuid(any());
    }

    @Test
    void emptyListWhenMemberHasNoAccount() {
        when(accountRepository.findByMemberUuidAndDeletedAtIsNullOrderByCreatedAtDesc(member.getMemberUuid()))
                .thenReturn(List.of());

        assertThat(accountService.getAccounts(member.getMemberUuid())).isEmpty();
        verify(memberRepository).findByMemberUuid(member.getMemberUuid());
        verify(memberRepository, never()).findByMemberUuidForUpdate(any());
    }

    @Test
    void missingKeyDoesNotSavePlaintext() {
        AccountService unconfigured = new AccountService(
                new CurrentMember(),
                new AccountNumberCipher(new MockEnvironment()),
                providerOf(accountRepository),
                providerOf(memberRepository));

        assertThatThrownBy(() -> unconfigured.createAccount(member.getMemberUuid(), request(true)))
                .isInstanceOf(IllegalStateException.class);
        verify(accountRepository, never()).saveAndFlush(any());
    }

    @Test
    void missingMemberDoesNotSave() {
        UUID missing = UUID.randomUUID();
        authenticate(missing);
        when(memberRepository.findByMemberUuid(missing)).thenReturn(Optional.empty());
        when(memberRepository.findByMemberUuidForUpdate(missing)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> accountService.createAccount(missing, request(false)))
                .isInstanceOf(BusinessException.class)
                .extracting(exception -> ((BusinessException) exception).getErrorCode())
                .isEqualTo(ErrorCode.MEMBER_NOT_FOUND);
        verify(accountRepository, never()).saveAndFlush(any());
    }

    private static AccountCreateRequestDto request(boolean defaultAccount) {
        return new AccountCreateRequestDto("홍길동", "예시은행", "000", ACCOUNT_NUMBER, defaultAccount);
    }

    private static void authenticate(UUID memberUuid) {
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
