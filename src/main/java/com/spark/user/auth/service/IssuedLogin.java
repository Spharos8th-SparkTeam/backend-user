package com.spark.user.auth.service;

import com.spark.user.user.dto.response.UserResponseDto;

// 컨트롤러가 프로필과 토큰을 나누기 위한 내부 결과다. 응답 본문으로 반환하지 않는다.
public final class IssuedLogin {

    private final UserResponseDto profile;
    private final String accessToken;

    public IssuedLogin(UserResponseDto profile, String accessToken) {
        this.profile = profile;
        this.accessToken = accessToken;
    }

    public UserResponseDto getProfile() {
        return profile;
    }

    public String getAccessToken() {
        return accessToken;
    }
}
