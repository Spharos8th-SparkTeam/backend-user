package com.spark.user.payout.service;

import com.spark.user.auth.CurrentMember;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.member.entity.Member;
import com.spark.user.member.repository.MemberRepository;
import com.spark.user.payout.dto.request.PayoutBankAccountCreateRequestDto;
import com.spark.user.payout.dto.request.PayoutOnboardingLinkRequestDto;
import com.spark.user.payout.dto.response.PayoutAccountResponseDto;
import com.spark.user.payout.dto.response.PayoutAccountStatusResponseDto;
import com.spark.user.payout.dto.response.PayoutOnboardingLinkResponseDto;
import com.spark.user.payout.entity.MemberPayoutAccount;
import com.spark.user.payout.entity.MemberStripeAccount;
import com.spark.user.payout.repository.MemberPayoutAccountRepository;
import com.spark.user.payout.repository.MemberStripeAccountRepository;
import com.spark.user.payout.stripe.StripeAccountLink;
import com.spark.user.payout.stripe.StripeBankAccount;
import com.spark.user.payout.stripe.StripeConnectClient;
import com.spark.user.payout.stripe.StripeConnectException;
import com.spark.user.payout.stripe.StripeConnectedAccount;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class PayoutOnboardingService {

    static final String PURPOSE_ONBOARD = "ONBOARD";
    static final String PURPOSE_UPDATE = "UPDATE";
    static final String LINK_ONBOARDING = "account_onboarding";
    static final String LINK_UPDATE = "account_update";
    static final String VERIFIED = "VERIFIED";
    static final String PENDING = "PENDING";
    static final String FAILED = "FAILED";

    private final CurrentMember currentMember;
    private final ObjectProvider<MemberRepository> memberRepository;
    private final ObjectProvider<MemberStripeAccountRepository> mappingRepository;
    private final ObjectProvider<MemberPayoutAccountRepository> payoutAccountRepository;
    private final StripeConnectClient stripeConnectClient;

    public PayoutOnboardingService(
            CurrentMember currentMember,
            ObjectProvider<MemberRepository> memberRepository,
            ObjectProvider<MemberStripeAccountRepository> mappingRepository,
            ObjectProvider<MemberPayoutAccountRepository> payoutAccountRepository,
            StripeConnectClient stripeConnectClient) {
        this.currentMember = currentMember;
        this.memberRepository = memberRepository;
        this.mappingRepository = mappingRepository;
        this.payoutAccountRepository = payoutAccountRepository;
        this.stripeConnectClient = stripeConnectClient;
    }

    public PayoutAccountStatusResponseDto getStatus(UUID userId) {
        currentMember.requireOwnUser(userId);
        requireMember(userId);
        return mappings().findByMemberUuid(userId)
                .map(mapping -> PayoutAccountStatusResponseDto.builder()
                        .userId(userId)
                        .registrationStatus(registrationStatus(retrieve(mapping.getStripeAccountId())))
                        .build())
                .orElseGet(() -> PayoutAccountStatusResponseDto.unregistered(userId));
    }

    @Transactional
    public PayoutOnboardingLinkResponseDto createOnboardingLink(
            UUID userId,
            PayoutOnboardingLinkRequestDto request) {
        currentMember.requireOwnUser(userId);
        String purpose = purpose(request);
        Member member = lockMember(userId);
        MemberStripeAccount mapping = mappings().findByMemberUuid(userId).orElse(null);
        if (PURPOSE_ONBOARD.equals(purpose)) {
            return onboard(member, mapping);
        }
        return update(mapping);
    }

    @Transactional
    public PayoutAccountResponseDto addBankAccount(UUID userId, PayoutBankAccountCreateRequestDto request) {
        currentMember.requireOwnUser(userId);
        lockMember(userId);
        String token = bankAccountToken(request);
        MemberStripeAccount mapping = mappings().findByMemberUuid(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYOUT_ACCOUNT_NOT_REGISTERED));
        if (!isComplete(retrieve(mapping.getStripeAccountId()))) {
            throw new BusinessException(ErrorCode.PAYOUT_LINK_PURPOSE_REJECTED);
        }
        StripeBankAccount created = createBank(mapping.getStripeAccountId(), token);
        sync(userId);
        MemberPayoutAccount row = payoutAccounts().findByExternalAccountId(created.id())
                .filter(account -> account.getDeletedAt() == null)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYOUT_ONBOARDING_UNAVAILABLE));
        if (!userId.equals(row.getMemberUuid())) {
            throw new BusinessException(ErrorCode.PAYOUT_ONBOARDING_UNAVAILABLE);
        }
        return toResponse(row);
    }

    @Transactional
    public List<PayoutAccountResponseDto> sync(UUID userId) {
        currentMember.requireOwnUser(userId);
        lockMember(userId);
        MemberStripeAccount mapping = mappings().findByMemberUuid(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYOUT_ACCOUNT_NOT_REGISTERED));
        StripeConnectedAccount account = retrieve(mapping.getStripeAccountId());
        List<StripeBankAccount> banks = listBanks(mapping.getStripeAccountId());
        if (banks.isEmpty()) {
            // 빈 목록은 그 Stripe 계정에 은행 계좌가 없는 상태다. 새 행은 만들지 않는다.
            softDeleteAccountsMissingFromStripe(userId, mapping.getStripeAccountId(), Set.of());
            return list(userId);
        }
        Set<String> seen = new HashSet<>();
        for (StripeBankAccount bank : banks) {
            String status = verificationStatus(account, bank);
            if (status == null) {
                continue;
            }
            seen.add(bank.id());
            MemberPayoutAccount row = payoutAccounts().findByExternalAccountId(bank.id())
                    .orElseGet(() -> MemberPayoutAccount.create(
                            userId,
                            mapping.getStripeAccountId(),
                            bank.id()));
            if (!userId.equals(row.getMemberUuid())) {
                throw new BusinessException(ErrorCode.PAYOUT_ONBOARDING_UNAVAILABLE);
            }
            row.applyStripeSummary(bank, status);
            payoutAccounts().saveAndFlush(row);
        }
        if (seen.isEmpty()) {
            // 항목은 있는데 ba_가 없으면 쓰레기 응답이다. 기존 행은 유지한다.
            throw new BusinessException(ErrorCode.PAYOUT_ONBOARDING_UNAVAILABLE);
        }
        softDeleteAccountsMissingFromStripe(userId, mapping.getStripeAccountId(), seen);
        ensureSingleVerifiedDefault(userId, banks);
        return list(userId);
    }

    private void softDeleteAccountsMissingFromStripe(UUID userId, String stripeAccountId, Set<String> seen) {
        LocalDateTime deletedAt = LocalDateTime.now();
        for (MemberPayoutAccount existing : payoutAccounts().findByMemberUuid(userId)) {
            if (existing.getDeletedAt() != null || existing.getExternalAccountId() == null) {
                continue;
            }
            if (!stripeAccountId.equals(existing.getStripeAccountId())) {
                continue;
            }
            if (!seen.contains(existing.getExternalAccountId())) {
                existing.markDeleted(deletedAt);
                payoutAccounts().saveAndFlush(existing);
            }
        }
    }

    @Transactional
    public void deleteAccount(UUID userId, UUID accountId) {
        currentMember.requireOwnUser(userId);
        lockMember(userId);
        MemberPayoutAccount account = requireOwnAccount(userId, accountId);
        deleteOnStripe(account.getStripeAccountId(), account.getExternalAccountId());
        account.markDeleted(LocalDateTime.now());
        payoutAccounts().saveAndFlush(account);
    }

    public List<PayoutAccountResponseDto> list(UUID userId) {
        currentMember.requireOwnUser(userId);
        requireMember(userId);
        return active(userId).stream()
                .sorted(Comparator.comparing(MemberPayoutAccount::isDefaultAccount).reversed()
                        .thenComparing(MemberPayoutAccount::getAccountUuid))
                .map(PayoutOnboardingService::toResponse)
                .toList();
    }

    public PayoutAccountResponseDto getAccount(UUID userId, UUID accountId) {
        currentMember.requireOwnUser(userId);
        requireMember(userId);
        return toResponse(requireOwnAccount(userId, accountId));
    }

    @Transactional
    public PayoutAccountResponseDto markDefault(UUID userId, UUID accountId) {
        currentMember.requireOwnUser(userId);
        lockMember(userId);
        MemberPayoutAccount selected = requireOwnAccount(userId, accountId);
        if (!VERIFIED.equals(selected.getVerificationStatus())) {
            throw new BusinessException(ErrorCode.PAYOUT_DEFAULT_NOT_VERIFIED);
        }
        for (MemberPayoutAccount current : active(userId)) {
            if (current.isDefaultAccount() && !current.getAccountUuid().equals(accountId)) {
                current.clearDefault();
                payoutAccounts().saveAndFlush(current);
            }
        }
        selected.markDefault();
        payoutAccounts().saveAndFlush(selected);
        return toResponse(selected);
    }

    // 완료된 계정에 account_onboarding을 다시 주면 Stripe가 창을 건너뛴다.
    private PayoutOnboardingLinkResponseDto onboard(Member member, MemberStripeAccount mapping) {
        if (mapping == null) {
            String accountId = createAccount(member);
            mapping = mappings().saveAndFlush(MemberStripeAccount.create(member.getMemberUuid(), accountId));
            return issue(mapping.getStripeAccountId(), PURPOSE_ONBOARD, LINK_ONBOARDING);
        }
        if (isComplete(retrieve(mapping.getStripeAccountId()))) {
            throw new BusinessException(ErrorCode.PAYOUT_LINK_PURPOSE_REJECTED);
        }
        return issue(mapping.getStripeAccountId(), PURPOSE_ONBOARD, LINK_ONBOARDING);
    }

    // 대시보드 없는 계정만 account_update 를 받는다. 완료된 연결의 은행 수정 창이다.
    private PayoutOnboardingLinkResponseDto update(MemberStripeAccount mapping) {
        if (mapping == null || !isComplete(retrieve(mapping.getStripeAccountId()))) {
            throw new BusinessException(ErrorCode.PAYOUT_LINK_PURPOSE_REJECTED);
        }
        return issue(mapping.getStripeAccountId(), PURPOSE_UPDATE, LINK_UPDATE);
    }

    private PayoutOnboardingLinkResponseDto issue(String stripeAccountId, String purpose, String linkType) {
        StripeAccountLink link = createLink(stripeAccountId, linkType);
        return PayoutOnboardingLinkResponseDto.builder()
                .url(link.url())
                .expiresAt(link.expiresAt())
                .purpose(purpose)
                .linkType(linkType)
                .build();
    }

    private void ensureSingleVerifiedDefault(UUID userId, List<StripeBankAccount> banks) {
        Map<String, Boolean> currencyDefault = new HashMap<>();
        for (StripeBankAccount bank : banks) {
            if (bank.id() != null) {
                currencyDefault.put(bank.id(), bank.defaultForCurrency());
            }
        }
        MemberPayoutAccount chosen = null;
        MemberPayoutAccount firstVerified = null;
        List<MemberPayoutAccount> rows = active(userId);
        for (MemberPayoutAccount row : rows) {
            if (!VERIFIED.equals(row.getVerificationStatus())) {
                continue;
            }
            if (firstVerified == null) {
                firstVerified = row;
            }
            if (chosen == null && Boolean.TRUE.equals(currencyDefault.get(row.getExternalAccountId()))) {
                chosen = row;
            }
        }
        if (chosen == null) {
            chosen = firstVerified;
        }
        for (MemberPayoutAccount row : rows) {
            boolean keep = chosen != null && row.getAccountUuid().equals(chosen.getAccountUuid());
            if (!keep && row.isDefaultAccount()) {
                row.clearDefault();
                payoutAccounts().saveAndFlush(row);
            }
        }
        if (chosen != null && !chosen.isDefaultAccount()) {
            chosen.markDefault();
            payoutAccounts().saveAndFlush(chosen);
        }
    }

    private List<MemberPayoutAccount> active(UUID userId) {
        return payoutAccounts().findByMemberUuid(userId).stream()
                .filter(row -> row.getDeletedAt() == null)
                .toList();
    }

    private MemberPayoutAccount requireOwnAccount(UUID userId, UUID accountId) {
        MemberPayoutAccount account = payoutAccounts().findByAccountUuid(accountId)
                .filter(row -> row.getDeletedAt() == null)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYOUT_ACCOUNT_NOT_REGISTERED));
        if (!userId.equals(account.getMemberUuid())) {
            throw new BusinessException(ErrorCode.OTHER_MEMBER_PROFILE);
        }
        return account;
    }

    // 수취가 active이고 현재 제출분이 없으면 new, verified, validated를 VERIFIED로 둔다.
    // 실패와 비활성 계좌는 VERIFIED가 아니므로 기본으로 고를 수 없다.
    static String verificationStatus(StripeConnectedAccount account, StripeBankAccount bank) {
        if (bank == null || bank.id() == null || !bank.id().startsWith("ba_")) {
            return null;
        }
        if ("verification_failed".equals(bank.status()) || "errored".equals(bank.status())) {
            return FAILED;
        }
        if (isComplete(account) && usableBankStatus(bank.status())) {
            return VERIFIED;
        }
        return PENDING;
    }

    private static boolean usableBankStatus(String status) {
        return "new".equals(status) || "verified".equals(status) || "validated".equals(status);
    }

    static String registrationStatus(StripeConnectedAccount account) {
        if (isComplete(account)) {
            return "COMPLETE";
        }
        return "INCOMPLETE";
    }

    private static boolean isComplete(StripeConnectedAccount account) {
        return account.recipientCapabilityActive() && !account.currentlyDue();
    }

    private static String bankAccountToken(PayoutBankAccountCreateRequestDto request) {
        if (request == null || request.getBankAccountToken() == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        String token = request.getBankAccountToken();
        if (!token.matches("btok_[A-Za-z0-9]+")) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        return token;
    }

    private static String purpose(PayoutOnboardingLinkRequestDto request) {
        if (request == null || request.getPurpose() == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        String purpose = request.getPurpose();
        if (!PURPOSE_ONBOARD.equals(purpose) && !PURPOSE_UPDATE.equals(purpose)) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        return purpose;
    }

    private static PayoutAccountResponseDto toResponse(MemberPayoutAccount account) {
        return PayoutAccountResponseDto.builder()
                .accountId(account.getAccountUuid())
                .userId(account.getMemberUuid())
                .stripeAccountId(account.getStripeAccountId())
                .externalAccountId(account.getExternalAccountId())
                .holderName(account.getHolderName())
                .bankName(account.getBankName())
                .bankCode(account.getBankCode())
                .last4(account.getLast4())
                .verificationStatus(account.getVerificationStatus())
                .defaultAccount(account.isDefaultAccount())
                .build();
    }

    private String createAccount(Member member) {
        try {
            return stripeConnectClient.createExpressAccount(
                    member.getMemberUuid(),
                    member.getEmail(),
                    member.getNickname());
        } catch (StripeConnectException exception) {
            throw new BusinessException(ErrorCode.PAYOUT_ONBOARDING_UNAVAILABLE);
        }
    }

    private StripeAccountLink createLink(String stripeAccountId, String linkType) {
        try {
            return stripeConnectClient.createAccountLink(stripeAccountId, linkType);
        } catch (StripeConnectException exception) {
            throw new BusinessException(ErrorCode.PAYOUT_ONBOARDING_UNAVAILABLE);
        }
    }

    private StripeConnectedAccount retrieve(String stripeAccountId) {
        try {
            return stripeConnectClient.retrieveAccount(stripeAccountId);
        } catch (StripeConnectException exception) {
            throw new BusinessException(ErrorCode.PAYOUT_ONBOARDING_UNAVAILABLE);
        }
    }

    private List<StripeBankAccount> listBanks(String stripeAccountId) {
        try {
            List<StripeBankAccount> banks = stripeConnectClient.listExternalBankAccounts(stripeAccountId);
            if (banks == null) {
                throw new BusinessException(ErrorCode.PAYOUT_ONBOARDING_UNAVAILABLE);
            }
            return banks;
        } catch (StripeConnectException exception) {
            throw new BusinessException(ErrorCode.PAYOUT_ONBOARDING_UNAVAILABLE);
        }
    }

    private StripeBankAccount createBank(String stripeAccountId, String bankAccountToken) {
        try {
            StripeBankAccount bank = stripeConnectClient.createExternalBankAccount(
                    stripeAccountId,
                    bankAccountToken);
            if (bank == null || bank.id() == null) {
                throw new BusinessException(ErrorCode.PAYOUT_ONBOARDING_UNAVAILABLE);
            }
            return bank;
        } catch (StripeConnectException exception) {
            throw new BusinessException(ErrorCode.PAYOUT_ONBOARDING_UNAVAILABLE);
        }
    }

    private void deleteOnStripe(String stripeAccountId, String externalAccountId) {
        try {
            stripeConnectClient.deleteExternalBankAccount(stripeAccountId, externalAccountId);
        } catch (StripeConnectException exception) {
            throw new BusinessException(ErrorCode.PAYOUT_ONBOARDING_UNAVAILABLE);
        }
    }

    private void requireMember(UUID userId) {
        if (members().findByMemberUuid(userId).isEmpty()) {
            throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
        }
    }

    private Member lockMember(UUID userId) {
        return members().findByMemberUuidForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
    }

    private MemberRepository members() {
        MemberRepository repository = memberRepository.getIfAvailable();
        if (repository == null) {
            throw new IllegalStateException("회원 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        }
        return repository;
    }

    private MemberStripeAccountRepository mappings() {
        MemberStripeAccountRepository repository = mappingRepository.getIfAvailable();
        if (repository == null) {
            throw new IllegalStateException("정산 계좌 매핑 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        }
        return repository;
    }

    private MemberPayoutAccountRepository payoutAccounts() {
        MemberPayoutAccountRepository repository = payoutAccountRepository.getIfAvailable();
        if (repository == null) {
            throw new IllegalStateException("정산 계좌 요약 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        }
        return repository;
    }
}
