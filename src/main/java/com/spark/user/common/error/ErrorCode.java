package com.spark.user.common.error;

import lombok.Getter;

@Getter
public enum ErrorCode {

    // HTTP 400 (4000~4099)
    INVALID_INPUT_VALUE(400, 4000, "입력값이 올바르지 않습니다."),
    REQUIRED_TERMS_NOT_AGREED(400, 4001, "필수 약관에 동의해야 합니다."),
    UNKNOWN_TERMS(400, 4002, "약관 정보를 확인해 주세요."),
    DUPLICATE_TERMS_AGREEMENT(400, 4003, "약관 동의 항목이 중복되었습니다."),
    EMAIL_NOT_VERIFIED(400, 4004, "이메일 인증을 완료해야 합니다."),
    EMAIL_VERIFICATION_EXPIRED(400, 4005, "이메일 인증이 만료되었습니다."),
    EMAIL_VERIFICATION_ALREADY_USED(400, 4006, "이미 사용된 이메일 인증입니다."),
    INVALID_VERIFICATION_CODE(400, 4007, "인증번호가 올바르지 않습니다."),
    VERIFICATION_NOT_FOUND(400, 4008, "이메일 인증 정보를 찾을 수 없습니다."),
    PASSWORD_TOO_LONG(400, 4011, "비밀번호는 72바이트를 넘을 수 없습니다."),
    EMAIL_PURPOSE_NOT_SUPPORTED(400, 4012, "지원하지 않는 이메일 인증 용도입니다."),
    // 가입·재설정·변경의 새 비밀번호가 같은 규칙이다. 로그인과 현재 비밀번호는 이 코드로 거절하지 않는다.
    INVALID_SIGNUP_PASSWORD(400, 4013,
            "비밀번호는 10~20자이며 숫자, 영문 대문자, 영문 소문자, 특수문자(! ~ - * ^) 중 3종류 이상이어야 합니다."),
    DEFAULT_ADDRESS_NOT_DELETABLE(400, 4014, "기본 배송지는 삭제할 수 없습니다."),
    // FIXME: 스키마는 활성 기본 배송지 0건을 허용한다. 삭제 4014가 기본을 남기므로 해제는 합의 전 이 번호로 거절한다. (#9)
    DEFAULT_ADDRESS_REQUIRED(400, 4015, "기본 배송지는 다른 배송지로 바꾼 뒤에 해제할 수 있습니다."),
    GOOGLE_EMAIL_MISMATCH(400, 4016, "Google 계정 이메일과 인증한 이메일이 다릅니다."),

    // HTTP 401 (4100~4199)
    INVALID_EMAIL_OR_PASSWORD(401, 4100, "이메일 또는 비밀번호가 올바르지 않습니다."),
    MEMBER_SUSPENDED(401, 4101, "정지된 회원은 로그인할 수 없습니다."),
    MEMBER_WITHDRAWN(401, 4102, "탈퇴한 회원은 로그인할 수 없습니다."),
    LOGIN_REQUIRED(401, 4103, "로그인이 필요합니다."),
    LOGIN_EXPIRED(401, 4104, "로그인이 만료되었습니다."),
    LOGIN_TOKEN_INVALID(401, 4105, "로그인 정보를 확인해 주세요."),
    SOCIAL_SIGNUP_REQUIRED(401, 4106, "소셜 회원가입이 필요합니다."),
    INVALID_GOOGLE_ID_TOKEN(401, 4107, "Google 로그인 정보를 확인해 주세요."),
    GOOGLE_AUTH_NOT_CONFIGURED(401, 4108, "Google 로그인을 사용할 수 없습니다."),
    // HTTP 503. 400은 4000, 401은 4100이라 5xx는 5030이다. 토큰 오류 4107과 섞지 않는다.
    GOOGLE_AUTH_UNAVAILABLE(503, 5030, "Google 인증을 일시적으로 사용할 수 없습니다."),

    // FIXME: 404 코드 대역 합의 전의 제안. 공유 명세에는 넣지 않는다. (#9)
    // 400은 4000, 401은 4100, 임시 403은 4300이라 비어 있는 404 자리는 4200이다.
    // 없는 배송지는 400/4000을 유지한다. 프로필 조회의 회원 부재는 이 번호로 바꾸지 않았다.
    MEMBER_NOT_FOUND(404, 4200, "회원 정보를 찾을 수 없습니다."),
    // FIXME: 404 대역은 #9와 같이 합의 전이다. 4201은 배송지가 쓰는 4200의 다음 번호이고 기존 코드와 겹치지 않는다.
    // 동기화·요약 조회·기본 지정에서 매핑이나 요약이 없을 때 쓴다. 상태 조회의 매핑 없음은 이 코드가 아니다. (#36)
    PAYOUT_ACCOUNT_NOT_REGISTERED(404, 4201, "정산 계좌가 등록되어 있지 않습니다."),

    // FIXME: 403 코드 대역이 정해지기 전의 임시 번호. 공유 명세에는 넣지 않는다. (#6)
    OTHER_MEMBER_PROFILE(403, 4300, "다른 회원의 정보는 조회할 수 없습니다."),
    ADMIN_AUTHORITY_UNCONFIRMED(403, 4301, "관리자 권한을 확인할 수 없습니다."),

    // FIXME: 409 코드 대역이 정해지기 전의 임시 번호 (#4)
    DUPLICATE_EMAIL(409, 4009, "이미 가입된 이메일입니다."),
    DUPLICATE_NICKNAME(409, 4010, "이미 사용 중인 닉네임입니다."),
    // FIXME: 409 대역 합의 전. 완료 계정의 ONBOARD와 미완료 계정의 UPDATE를 거절한다. (#36)
    // 400/4016 Google 이메일 불일치와 번호가 같다. HTTP 상태가 달라 소셜 코드와 같이 둔다.
    PAYOUT_LINK_PURPOSE_REJECTED(409, 4016, "정산 계좌 링크 용도가 계정 상태와 맞지 않습니다."),
    // FIXME: 409 대역 합의 전. VERIFIED가 아닌 요약은 기본 계좌가 될 수 없다. (#36)
    // 409/4017 소셜 계정 중복과 번호가 같다. 호출 경로가 달라 소셜 코드와 같이 둔다.
    PAYOUT_DEFAULT_NOT_VERIFIED(409, 4017, "인증된 정산 계좌만 기본으로 지정할 수 있습니다."),
    // 같은 이메일의 기존 회원은 자동으로 연결하지 않는다. 계정 연결 API는 이번 범위가 아니다.
    DUPLICATE_SOCIAL_ACCOUNT(409, 4017, "이미 연결된 소셜 계정입니다."),
    // FIXME: 410 대역 합의 전. 4018은 위 4017 다음이고 소셜 코드와 겹치지 않는다.
    // 옛 POST/GET /account는 요약 저장과 Stripe 호출 없이 이 코드로 거절한다. (#36)
    LEGACY_ACCOUNT_API_RETIRED(410, 4018,
            "이 경로는 사용하지 않습니다. 정산 계좌는 payout-account 온보딩과 payout-accounts를 사용하세요."),

    // HTTP 429 (9000~). common-api의 예외 범위다.
    EMAIL_SEND_TOO_FREQUENT(429, 9000, "이메일 인증번호 재발송 대기 시간이 지나지 않았습니다."),
    EMAIL_SEND_LIMIT_EXCEEDED(429, 9001, "이메일 인증번호 발송 횟수를 초과했습니다."),
    EMAIL_VERIFICATION_ATTEMPT_LIMIT(429, 9002, "이메일 인증 시도 횟수를 초과했습니다."),

    // FIXME: 502 대역은 합의 전이다. 5020은 기존 코드와 겹치지 않는다.
    // 설정이 없거나 Stripe 호출에 실패하면 완료로 보지 않는다. (#35)
    PAYOUT_ONBOARDING_UNAVAILABLE(502, 5020, "정산 계좌 온보딩을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.");

    private final int httpStatus;
    private final int code;
    private final String message;

    ErrorCode(int httpStatus, int code, String message) {
        this.httpStatus = httpStatus;
        this.code = code;
        this.message = message;
    }
}
