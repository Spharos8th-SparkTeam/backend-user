package com.spark.user.common.crypto;

// 비밀번호와 이메일 인증번호처럼 다시 보여 주지 않는 값의 일방향 해시.
public interface OneWayHasher {

    String hash(String rawSecret);

    boolean matches(String rawSecret, String encodedSecret);
}
