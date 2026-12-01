package com.spark.user.user.controller;

import com.spark.user.common.config.SwaggerConfig;
import com.spark.user.user.dto.request.UserUpdateRequestDto;
import com.spark.user.user.dto.response.UserResponseDto;
import com.spark.user.user.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
@Tag(name = "회원", description = "회원 프로필")
@SecurityRequirement(name = SwaggerConfig.BEARER_AUTH)
public class UserController {

    private final UserService userService;

    @GetMapping("/{userId}")
    @Operation(
            summary = "회원 조회",
            description = "로그인 200의 userId와 Authorization을 쓴다. "
                    + "Swagger Authorize에는 Bearer를 뺀 토큰 문자열만 넣는다. "
                    + "curl과 프론트는 Authorization에 Bearer를 한 번 붙인다. "
                    + "토큰의 회원 UUID와 경로 userId가 같을 때만 저장된 프로필을 반환한다. userId는 회원 UUID다. "
                    + "토큰이 없으면 401이고, 다른 회원이면 403이다.")
    public UserResponseDto getUser(@PathVariable UUID userId) {
        return userService.getUser(userId);
    }

    @PatchMapping("/{userId}")
    @Operation(summary = "회원 수정", description = "로그인한 회원의 userId만 받는다. 데이터는 저장하지 않는다.")
    public UserResponseDto updateUser(
            @PathVariable UUID userId,
            @Valid @RequestBody UserUpdateRequestDto request) {
        return userService.updateUser(userId, request);
    }

    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "회원 탈퇴", description = "로그인한 회원의 userId만 받는다. 데이터는 삭제하지 않는다.")
    public void deleteUser(@PathVariable UUID userId) {
        userService.deleteUser(userId);
    }
}
