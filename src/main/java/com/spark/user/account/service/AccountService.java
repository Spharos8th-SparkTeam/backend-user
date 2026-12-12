package com.spark.user.account.service;

import com.spark.user.account.dto.request.AccountCreateRequestDto;
import com.spark.user.auth.CurrentMember;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class AccountService {

    private final CurrentMember currentMember;

    public AccountService(CurrentMember currentMember) {
        this.currentMember = currentMember;
    }

    public void rejectLegacyAccountList(UUID userId) {
        currentMember.requireOwnUser(userId);
        throw new BusinessException(ErrorCode.LEGACY_ACCOUNT_API_RETIRED);
    }

    // request 필드는 읽지 않는다. 요약 테이블과 Stripe에는 넣지 않는다.
    public void rejectLegacyAccountCreate(UUID userId, AccountCreateRequestDto request) {
        currentMember.requireOwnUser(userId);
        throw new BusinessException(ErrorCode.LEGACY_ACCOUNT_API_RETIRED);
    }
}
