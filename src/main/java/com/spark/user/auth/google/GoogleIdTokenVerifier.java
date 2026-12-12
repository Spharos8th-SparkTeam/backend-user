package com.spark.user.auth.google;

// Google 인증서 조회와 ID 토큰 검증은 이 경계 뒤에서만 한다.
public interface GoogleIdTokenVerifier {

    GoogleIdentity verify(String idToken);
}
