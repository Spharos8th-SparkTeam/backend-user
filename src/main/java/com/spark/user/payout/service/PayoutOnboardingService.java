package com.spark.user.payout.service;

import com.spark.user.auth.CurrentMember;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import com.spark.user.member.repository.MemberRepository;
import com.spark.user.payout.dto.response.PayoutAccountInternalResponseDto;
import com.spark.user.payout.dto.response.PayoutAccountStatusResponseDto;
import com.spark.user.payout.dto.response.PayoutOnboardingLinkResponseDto;
import com.spark.user.payout.entity.MemberStripeAccount;
import com.spark.user.payout.repository.MemberStripeAccountRepository;
import com.spark.user.payout.stripe.StripeAccountLink;
import com.spark.user.payout.stripe.StripeConnectClient;
import com.spark.user.payout.stripe.StripeConnectException;
import com.spark.user.payout.stripe.StripeConnectedAccount;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class PayoutOnboardingService {

    private final CurrentMember currentMember;
    private final ObjectProvider<MemberRepository> memberRepository;
    private final ObjectProvider<MemberStripeAccountRepository> mappingRepository;
    private final StripeConnectClient stripeConnectClient;

    public PayoutOnboardingService(
            CurrentMember currentMember,
            ObjectProvider<MemberRepository> memberRepository,
            ObjectProvider<MemberStripeAccountRepository> mappingRepository,
            StripeConnectClient stripeConnectClient) {
        this.currentMember = currentMember;
        this.memberRepository = memberRepository;
        this.mappingRepository = mappingRepository;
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

    // Bearer와 Gateway의 X-Internal-Token은 requireOwnUser가 경로 userId와 비교한다.
    public PayoutAccountInternalResponseDto getPayoutAccount(UUID userId) {
        currentMember.requireOwnUser(userId);
        return mappings().findByMemberUuid(userId)
                .map(mapping -> registered(userId, mapping.getStripeAccountId()))
                .orElseGet(() -> PayoutAccountInternalResponseDto.unregistered(userId));
    }

    public PayoutOnboardingLinkResponseDto createOnboardingLink(UUID userId) {
        currentMember.requireOwnUser(userId);
        requireMember(userId);
        MemberStripeAccount mapping = mappings().findByMemberUuid(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYOUT_ACCOUNT_NOT_REGISTERED));
        StripeAccountLink link = createLink(mapping.getStripeAccountId());
        return PayoutOnboardingLinkResponseDto.builder()
                .url(link.url())
                .expiresAt(link.expiresAt())
                .build();
    }

    // 복귀 URL에 도착해도 로컬에서 완료로 바꾸지 않는다. Stripe가 돌려준 요구사항만 본다.
    static String registrationStatus(StripeConnectedAccount account) {
        if (account.detailsSubmitted() && account.payoutsEnabled() && !account.currentlyDue()) {
            return "COMPLETE";
        }
        return "INCOMPLETE";
    }

    // 예금주, 은행명, last4는 Stripe 조회 결과만 응답에 담는다. 매핑 행은 바꾸지 않는다.
    private PayoutAccountInternalResponseDto registered(UUID userId, String stripeAccountId) {
        StripeConnectedAccount account = retrieve(stripeAccountId);
        return PayoutAccountInternalResponseDto.builder()
                .userId(userId)
                .registrationStatus(registrationStatus(account))
                .stripeAccountId(stripeAccountId)
                .holderName(account.holderName())
                .bankName(account.bankName())
                .last4(account.last4())
                .build();
    }

    private StripeAccountLink createLink(String stripeAccountId) {
        try {
            return stripeConnectClient.createOnboardingLink(stripeAccountId);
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

    private void requireMember(UUID userId) {
        MemberRepository members = memberRepository.getIfAvailable();
        if (members == null) {
            throw new IllegalStateException("회원 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        }
        if (members.findByMemberUuid(userId).isEmpty()) {
            throw new BusinessException(ErrorCode.MEMBER_NOT_FOUND);
        }
    }

    private MemberStripeAccountRepository mappings() {
        MemberStripeAccountRepository repository = mappingRepository.getIfAvailable();
        if (repository == null) {
            throw new IllegalStateException("정산 계좌 매핑 저장소가 없습니다. local 또는 dev 프로필이 필요합니다.");
        }
        return repository;
    }
}
