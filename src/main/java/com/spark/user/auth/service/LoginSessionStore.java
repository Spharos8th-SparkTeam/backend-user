package com.spark.user.auth.service;

import java.util.UUID;

public interface LoginSessionStore {

    String open(UUID memberUuid);

    // 성공 회전은 액세스 토큰 발급까지 같은 작업으로 끝난다. 재사용 폐기는 발급 예외와 따로 커밋된다.
    RefreshRotation rotate(String refreshToken, AccessTokenIssuer accessTokenIssuer);

    // 이미 폐기됐거나 모르는 토큰이면 null이다. 다른 세션은 건드리지 않는다.
    UUID logout(String refreshToken);

    void revokeAll(UUID memberUuid);
}
