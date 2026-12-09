package com.spark.user.common.error;

import com.spark.user.auth.google.GoogleIdentity;
import lombok.Getter;

// 검증된 Google 계정에 회원 연결이 없을 때다. 액세스 토큰은 발급하지 않는다.
@Getter
public class SocialSignupRequiredException extends RuntimeException {

    private final String email;

    private final boolean emailInputRequired;

    private final boolean emailVerificationRequired;

    public SocialSignupRequiredException(
            String email,
            boolean emailInputRequired,
            boolean emailVerificationRequired) {
        super(ErrorCode.SOCIAL_SIGNUP_REQUIRED.getMessage());
        this.email = email == null || email.isBlank() ? null : email.trim();
        this.emailInputRequired = emailInputRequired;
        this.emailVerificationRequired = emailVerificationRequired;
    }

    public static SocialSignupRequiredException from(GoogleIdentity identity) {
        if (identity.isEmailTrusted()) {
            return new SocialSignupRequiredException(identity.getEmail(), false, false);
        }
        if (identity.getEmail() != null) {
            return new SocialSignupRequiredException(identity.getEmail(), false, true);
        }
        return new SocialSignupRequiredException(null, true, true);
    }
}
