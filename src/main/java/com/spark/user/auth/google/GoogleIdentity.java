package com.spark.user.auth.google;

// 검증을 통과한 Google ID 토큰의 식별 값이다. 원문 토큰은 담지 않는다.
public final class GoogleIdentity {

    private final String subject;

    // 이메일 클레임이 있고 길이가 맞을 때만 채운다. email_verified가 아니어도 남긴다.
    private final String email;

    // 검증된 Gmail이거나, email_verified가 참이고 hd가 있는 Workspace일 때만 참이다.
    private final boolean emailTrusted;

    public GoogleIdentity(String subject, String verifiedEmail) {
        this(subject, verifiedEmail, verifiedEmail != null && !verifiedEmail.isBlank());
    }

    public GoogleIdentity(String subject, String email, boolean emailTrusted) {
        this.subject = subject;
        if (email == null || email.isBlank()) {
            this.email = null;
            this.emailTrusted = false;
            return;
        }
        this.email = email.trim();
        this.emailTrusted = emailTrusted;
    }

    public String getSubject() {
        return subject;
    }

    public String getEmail() {
        return email;
    }

    public boolean isEmailTrusted() {
        return emailTrusted;
    }

    // 신뢰된 주소만 반환한다. 없거나 자체 확인이 필요하면 null이다.
    public String getVerifiedEmail() {
        return emailTrusted ? email : null;
    }
}
