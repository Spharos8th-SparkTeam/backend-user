package com.spark.user.auth;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;

// 토큰이 실린 응답이 공유 캐시에 남지 않게 한다.
public final class TokenResponseHeaders {

    private TokenResponseHeaders() {
    }

    public static void noStore(HttpServletResponse response) {
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        response.setHeader(HttpHeaders.PRAGMA, "no-cache");
    }
}
