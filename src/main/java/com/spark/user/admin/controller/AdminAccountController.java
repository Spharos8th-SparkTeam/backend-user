package com.spark.user.admin.controller;

import com.spark.user.admin.dto.response.AdminAccountResponseDto;
import com.spark.user.admin.service.AdminAccountService;
import com.spark.user.common.config.SwaggerConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
@Tag(name = "관리자", description = "관리자 계정")
@SecurityRequirement(name = SwaggerConfig.BEARER_AUTH)
public class AdminAccountController {

    private final AdminAccountService adminAccountService;

    @GetMapping("/{userId}")
    @Operation(
            summary = "회원 상세 조회",
            description = "관리자 권한 계약이 없어 조회하지 않는다. userId는 회원 UUID다. "
                    + "역할 값을 추측해 열지 않는다.")
    public AdminAccountResponseDto getAdminAccount(@PathVariable UUID userId) {
        return adminAccountService.getAdminAccount(userId);
    }
}
