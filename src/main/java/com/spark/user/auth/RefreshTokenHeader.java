package com.spark.user.auth;

// 리프레시 토큰은 응답 본문에 넣지 않는다. Next.js 서버가 이 헤더를 읽는다.
public final class RefreshTokenHeader {

    public static final String NAME = "X-Refresh-Token";

    private RefreshTokenHeader() {
    }
}
