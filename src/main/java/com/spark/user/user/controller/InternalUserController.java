package com.spark.user.user.controller;

import com.spark.user.auth.ServiceApiToken;
import com.spark.user.user.dto.response.MemberSnapshotResponseDto;
import com.spark.user.user.service.UserService;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/internal/users")
@RequiredArgsConstructor
public class InternalUserController {

    private final ServiceApiToken serviceApiToken;
    private final UserService userService;

    @GetMapping("/{userId}/snapshot")
    public MemberSnapshotResponseDto getMemberSnapshot(@PathVariable UUID userId) {
        serviceApiToken.require();
        return userService.getMemberSnapshot(userId);
    }
}
