package com.spark.user.auth.service;

import java.util.UUID;

public interface LoginSessionStore {

    String open(UUID memberUuid);

    RefreshRotation rotate(String refreshToken);

    // 이미 폐기됐거나 모르는 토큰이면 null이다. 다른 세션은 건드리지 않는다.
    UUID logout(String refreshToken);

    void revokeAll(UUID memberUuid);
}
