package com.spark.user.admin.service;

import com.spark.user.admin.dto.response.AdminAccountResponseDto;
import com.spark.user.auth.CurrentMember;
import com.spark.user.common.error.BusinessException;
import com.spark.user.common.error.ErrorCode;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class AdminAccountService {

    private final CurrentMember currentMember;

    public AdminAccountService(CurrentMember currentMember) {
        this.currentMember = currentMember;
    }

    // TODO: 관리자 조회 구현. 권한 계약이 생기기 전에는 대상 UUID로 권한을 대신하지 않는다.
    public AdminAccountResponseDto getAdminAccount(UUID userId) {
        currentMember.requireMemberUuid();
        throw new BusinessException(ErrorCode.ADMIN_AUTHORITY_UNCONFIRMED);
    }
}
