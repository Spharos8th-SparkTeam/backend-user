package com.spark.user.auth;

import jakarta.servlet.http.HttpServletResponse;

import java.util.UUID;

// 발급과 전달을 나눈다. 전달은 로그인 응답의 Authorization에 Bearer 토큰을 둔다.
public interface LoginAccessToken {

    String issue(UUID memberUuid);

    void deliver(String accessToken, HttpServletResponse response);
}
