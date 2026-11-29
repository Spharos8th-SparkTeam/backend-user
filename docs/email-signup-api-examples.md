# 이메일 가입 증표 예시

로컬 브랜치 초안이다. 공유 명세 `docs/api-specification-fixed.csv`는 프론트 계약 합의 전 상태로 유지한다. 이 파일은 수정하지 않았고, 확정 표시도 하지 않았다.

약관은 `docs/sql/member-schema.sql`을 유지한다. DB에는 약관 메타데이터와 HTML 주소(`content_url`)를 저장하고 `GET /api/v1/terms`는 `contentUrl`을 반환한다. 만 14세 항목과 안전결제 약관의 차이는 프론트 확인 사항이다.

시각은 예시 값이다. 증표 원문은 SIGNUP 확인 성공 응답으로만 전달하고, DB와 로그에는 해시만 남긴다.

SIGNUP만 발송·확인 횟수를 제한한다. 아래 수는 팀 합의 전 로컬 검증용 임시값이다. 재발송 간격 60초, 시간당 발송 5회, 잘못된 인증번호 5회 뒤 15분 잠금. 인증번호 유효 시간도 명세에 없어 임시 10분이다. 재발송은 실패 횟수를 지우지 않는다. 잠금 중에는 올바른 인증번호도 거절한다. 10분 코드는 15분 잠금이 끝나는 시점보다 먼저 만료된다. 잠금 해제 후 프론트는 새 번호를 다시 받아 확인해야 한다. 다른 용도는 아직 제한하지 않는다.

프론트는 SIGNUP 확인 `200`의 `verificationToken`을 `POST /api/v1/auth/signup`에 넣어 보낸다. 발송 `201`에는 증표가 없다.

중복 이메일 `409` / `4009`, 중복 닉네임 `409` / `4010`은 409 내부 코드 대역이 정해지기 전의 임시 번호다.

`MAIL_HOST`가 있으면 `SmtpEmailSender`가 SMTP로 인증번호를 보낸다. 없으면 `UnconfiguredEmailSender`가 실패하고 챌린지는 롤백된다. 계정을 쓰는 Dev SMTP는 `MAIL_SMTP_STARTTLS=true`가 필수다. Dev SMTP 호스트, 포트, 계정, 발신 주소와 Config Client 연결은 아직 없다.

가입 비밀번호는 UTF-8 기준 72바이트를 넘으면 해시하기 전에 거절한다. 프론트의 10~20자·문자 조합 규칙은 정하지 않았다. 공개 이메일 인증은 `SIGNUP`만 처리한다.

## 인증번호 발송

`POST /api/v1/email/verifications`

요청

```json
{
  "email": "user@example.com",
  "purpose": "SIGNUP"
}
```

응답 `201`

```json
{
  "email": "user@example.com",
  "purpose": "SIGNUP",
  "expiresAt": "2026-11-29T20:10:00"
}
```

`verificationToken`은 없다.

## SIGNUP 인증 확인

`POST /api/v1/email/verifications`

요청

```json
{
  "email": "user@example.com",
  "purpose": "SIGNUP",
  "verificationCode": "123456"
}
```

응답 `200`

```json
{
  "email": "user@example.com",
  "purpose": "SIGNUP",
  "expiresAt": "2026-11-29T20:10:00",
  "verificationToken": "example-verification-token"
}
```

`SIGNUP`이 아닌 용도의 확인 성공에는 `verificationToken`을 넣지 않는다. 재발송은 확인 전에 같은 발송 요청을 다시 호출한다. 가입은 마지막으로 확인한 증표만 인정한다.

## 회원가입

`POST /api/v1/auth/signup`

요청

```json
{
  "email": "user@example.com",
  "verificationToken": "example-verification-token",
  "nickname": "respark",
  "password": "Password123!",
  "preferredLanguage": "ko",
  "agreements": [
    { "termsId": "a1000001-0000-4000-8000-000000000001", "agreed": true },
    { "termsId": "a1000001-0000-4000-8000-000000000002", "agreed": true },
    { "termsId": "a1000001-0000-4000-8000-000000000003", "agreed": true }
  ]
}
```

응답 `201`

```json
{
  "userId": "11111111-1111-4111-8111-111111111111",
  "email": "user@example.com",
  "nickname": "respark",
  "profileImageKey": null,
  "preferredLanguage": "ko",
  "status": "ACTIVE",
  "emailVerifiedAt": "2026-11-29T20:01:00"
}
```

비밀번호와 증표는 응답에 없다. 마케팅 약관(`a1000001-0000-4000-8000-000000000004`)은 선택이다.

## 실패

공통 필드는 `timestamp`, `status`, `code`, `message`다.

- 증표 없음, 증표 불일치, 다른 이메일 증표, 재발송 뒤 이전 증표, 확인 전 인증번호를 증표로 보낸 경우: `400` / `4004`. 회원은 저장되지 않는다.
- 만료: `400` / `4005`
- 이미 가입에 사용한 증표: `400` / `4006`
- 같은 증표의 동시 가입은 하나만 `201`이고 나머지는 `4006`이다.
- 가입 저장이 롤백되면 만료 전에는 같은 증표로 다시 시도할 수 있다.
- SIGNUP 재발송 간격 안: `429` / `9000`. 챌린지는 추가되지 않는다.
- SIGNUP 시간당 발송 한도 초과: `429` / `9001`
- SIGNUP 인증번호가 아직 한도 안이면 `400` / `4007`이고 실패 횟수는 남는다. 거절 예외로 횟수가 롤백되지 않는다.
- 5번째 실패부터 잠금이 끝날 때까지: `429` / `9002`. 재발송 뒤에도 횟수와 잠금은 유지된다. 올바른 번호도 거절한다. 잠금 중에 다시 받은 번호도 잠금이 끝나기 전에는 `9002`다.
- 잠금이 걸리기 전에 받은 10분 번호는 15분 잠금 해제 시점에 만료다. 그 번호로 확인하면 `400` / `4005`이고 `verificationToken`은 없다.
- 잠금 해제 후 흐름은 새 번호 발송 `201` → 그 번호 확인 `200`과 `verificationToken` → 가입 요청에 그 증표를 넣어 `201`이다. 잠금 중에 받은 번호도 발급 후 10분이면 만료되므로, 잠금 15분이 지난 뒤에는 그 번호로 확인하지 않고 새 발송이 필요하다.
- 중복 이메일: `409` / `4009`. 중복 닉네임: `409` / `4010`. 409 내부 코드 대역 합의 전의 임시 번호다.
- 비밀번호 UTF-8 길이가 72바이트를 넘으면 `400` / `4011`. 회원은 저장되지 않는다. ASCII 73자와 한글 25자(75바이트)가 이 경우에 해당한다.
- `agreements`에 `null` 요소가 있으면 `400`이다. 회원은 저장되지 않는다.
- `PASSWORD_RESET`, `PASSWORD_CHANGE`, `WITHDRAW`의 발송과 확인은 `400` / `4012`이고 메일을 보내지 않는다.

시도 제한 `429`

```json
{
  "timestamp": "2026-11-29 20:01:00.000",
  "status": 429,
  "code": 9002,
  "message": "이메일 인증 시도 횟수를 초과했습니다."
}
```

증표 없음 `400`

```json
{
  "timestamp": "2026-11-29 20:01:00.000",
  "status": 400,
  "code": 4004,
  "message": "이메일 인증을 완료해야 합니다."
}
```
