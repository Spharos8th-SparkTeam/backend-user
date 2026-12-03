package com.spark.user.account.service;

import com.spark.user.account.AccountNumberCipher;
import com.spark.user.account.EncryptedAccountNumber;
import com.spark.user.account.dto.request.AccountCreateRequestDto;
import com.spark.user.account.dto.request.AccountUpdateRequestDto;
import com.spark.user.account.dto.response.AccountResponseDto;
import com.spark.user.account.entity.PayoutAccount;
import com.spark.user.account.repository.PayoutAccountRepository;
import com.spark.user.auth.CurrentMember;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.member.repository.MemberRepository;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Service
public class AccountService {

    private final CurrentMember currentMember;
    private final AccountNumberCipher accountNumberCipher;
    private final ObjectProvider<PayoutAccountRepository> payoutAccountRepository;
    private final ObjectProvider<MemberRepository> memberRepository;

    public AccountService(
            CurrentMember currentMember,
            AccountNumberCipher accountNumberCipher,
            ObjectProvider<PayoutAccountRepository> payoutAccountRepository,
            ObjectProvider<MemberRepository> memberRepository) {
        this.currentMember = currentMember;
        this.accountNumberCipher = accountNumberCipher;
        this.payoutAccountRepository = payoutAccountRepository;
        this.memberRepository = memberRepository;
    }

    @Transactional(readOnly = true)
    public List<AccountResponseDto> getAccounts(UUID userId) {
        currentMember.requireOwnUser(userId);
        requireMember(userId);
        return accounts().findByMemberUuidAndDeletedAtIsNullOrderByCreatedAtDesc(userId).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public AccountResponseDto createAccount(UUID userId, AccountCreateRequestDto request) {
        currentMember.requireOwnUser(userId);
        lockOwnMember(userId);
        boolean makeDefault = Boolean.TRUE.equals(request.getDefaultAccount());
        if (makeDefault) {
            clearCurrentDefaults(userId);
        }
        EncryptedAccountNumber encrypted = accountNumberCipher.encrypt(request.getAccountNumber());
        PayoutAccount account = PayoutAccount.create(
                userId,
                request.getHolderName(),
                request.getBankName(),
                request.getBankCode(),
                encrypted.cipherText(),
                encrypted.keyId(),
                makeDefault);
        accounts().saveAndFlush(account);
        return toResponse(account);
    }

    @Transactional
    public AccountResponseDto updateAccount(UUID userId, UUID accountId, AccountUpdateRequestDto request) {
        currentMember.requireOwnUser(userId);
        lockOwnMember(userId);
        PayoutAccount account = requireOwnAccount(userId, accountId);
        if (Boolean.TRUE.equals(request.getDefaultAccount())) {
            clearCurrentDefaults(userId);
            account.markDefault();
        } else if (Boolean.FALSE.equals(request.getDefaultAccount())) {
            account.clearDefault();
        }
        account.change(request.getHolderName(), request.getBankName(), request.getBankCode());
        if (request.getAccountNumber() != null) {
            EncryptedAccountNumber encrypted = accountNumberCipher.encrypt(request.getAccountNumber());
            account.replaceCipher(encrypted.cipherText(), encrypted.keyId());
        }
        accounts().saveAndFlush(account);
        return toResponse(account);
    }

    @Transactional
    public void deleteAccount(UUID userId, UUID accountId) {
        currentMember.requireOwnUser(userId);
        lockOwnMember(userId);
        PayoutAccount account = requireOwnAccount(userId, accountId);
        account.markDeleted(LocalDateTime.now());
        accounts().saveAndFlush(account);
    }

    private void clearCurrentDefaults(UUID userId) {
        List<PayoutAccount> defaults =
                accounts().findByMemberUuidAndDefaultAccountTrueAndDeletedAtIsNull(userId);
        for (PayoutAccount current : defaults) {
            current.clearDefault();
        }
        if (!defaults.isEmpty()) {
            accounts().saveAllAndFlush(defaults);
        }
    }

    private PayoutAccount requireOwnAccount(UUID userId, UUID accountId) {
        // 404 코드 대역이 없어 없는 계좌는 배송지와 같이 기존 400을 쓴다. 다른 회원 소유는 임시 403을 재사용한다.
        PayoutAccount account = accounts().findByAccountUuidAndDeletedAtIsNull(accountId)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_INPUT_VALUE));
        if (!userId.equals(account.getMemberUuid())) {
            throw new BusinessException(ErrorCode.OTHER_MEMBER_PROFILE);
        }
        return account;
    }

    // 계좌와 기본 계좌는 이 잠금 다음에 읽는다.
    private void lockOwnMember(UUID userId) {
        if (members().findByMemberUuidForUpdate(userId).isEmpty()) {
            throw missingMember();
        }
    }

    private void requireMember(UUID userId) {
        if (members().findByMemberUuid(userId).isEmpty()) {
            throw missingMember();
        }
    }

    // 토큰과 경로가 같아도 원장 행이 없으면 500이 아니다. 404/4200은 합의 전 제안이다.
    private static BusinessException missingMember() {
        return new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
    }

    private AccountResponseDto toResponse(PayoutAccount account) {
        return AccountResponseDto.builder()
                .accountId(account.getAccountUuid())
                .userId(account.getMemberUuid())
                .holderName(account.getHolderName())
                .bankName(account.getBankName())
                .bankCode(account.getBankCode())
                .defaultAccount(account.isDefaultAccount())
                .build();
    }

    private PayoutAccountRepository accounts() {
        PayoutAccountRepository repository = payoutAccountRepository.getIfAvailable();
        if (repository == null) {
            throw new IllegalStateException("정산 계좌 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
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
