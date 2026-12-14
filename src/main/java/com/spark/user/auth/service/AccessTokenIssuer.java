package com.spark.user.auth.service;

import java.util.UUID;

// 갱신 트랜잭션 안에서만 호출한다. 예외가 나면 그 트랜잭션의 토큰 회전은 커밋하지 않는다.
@FunctionalInterface
public interface AccessTokenIssuer {

    String issue(UUID memberUuid);
}
