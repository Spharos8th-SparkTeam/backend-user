package com.spark.user.auth.service;

import com.spark.user.common.error.ErrorCode;
import com.spark.user.member.entity.Member;

// 컨트롤러로 나가기 전에 트랜잭션이 끝나야 하는 갱신 결과다. 실패도 예외로 던지지 않는다.
public final class RefreshRotation {

    private final ErrorCode errorCode;
    private final Member member;
    private final String refreshToken;

    private RefreshRotation(ErrorCode errorCode, Member member, String refreshToken) {
        this.errorCode = errorCode;
        this.member = member;
        this.refreshToken = refreshToken;
    }

    public static RefreshRotation issued(Member member, String refreshToken) {
        return new RefreshRotation(null, member, refreshToken);
    }

    public static RefreshRotation rejected(ErrorCode errorCode) {
        return new RefreshRotation(errorCode, null, null);
    }

    public boolean issued() {
        return errorCode == null;
    }

    public ErrorCode getErrorCode() {
        return errorCode;
    }

    public Member getMember() {
        return member;
    }

    public String getRefreshToken() {
        return refreshToken;
    }
}
