package com.spark.user.account.service;

import com.spark.user.account.dto.request.AccountCreateRequestDto;
import com.spark.user.account.dto.response.AccountResponseDto;
import com.spark.user.auth.CurrentMember;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class AccountService {

    private final CurrentMember currentMember;

    public AccountService(CurrentMember currentMember) {
        this.currentMember = currentMember;
    }

    // TODO: 정산 계좌 조회 구현. 조회 전에는 본인 경로만 통과한다.
    public AccountResponseDto getAccount(UUID userId) {
        currentMember.requireOwnUser(userId);
        return AccountResponseDto.builder()
                .userId(userId)
                .build();
    }

    // TODO: 계좌번호 암호화 후 저장 구현. 저장 전에는 본인 경로만 통과한다.
    public AccountResponseDto createAccount(UUID userId, AccountCreateRequestDto request) {
        currentMember.requireOwnUser(userId);
        return AccountResponseDto.builder()
                .accountId(UUID.randomUUID())
                .userId(userId)
                .holderName(request.getHolderName())
                .bankName(request.getBankName())
                .bankCode(request.getBankCode())
                .defaultAccount(request.getDefaultAccount())
                .build();
    }
}
