# 이메일 가입 증표 예시

이메일 가입 요청·응답은 이 문서와 `docs/api-specification-fixed.csv`의 회원가입 행을 맞춘다. 다른 API 행은 바꾸지 않았다.

약관 HTML 게시는 후속이다. `docs/sql/member-schema.sql`은 유지한다. DB에는 약관 메타데이터와 HTML 주소(`content_url`)를 저장하고 `GET /api/v1/terms`는 `contentUrl`을 반환한다. 가입은 필수 약관 동의를 검사한다. 만 14세 항목과 안전결제 약관의 차이는 프론트 확인 사항이다.

시각은 예시 값이다. 증표 원문은 SIGNUP 확인 성공 응답으로만 전달하고, DB와 로그에는 해시만 남긴다.

SIGNUP만 발송·확인 횟수를 제한한다. 아래 수는 팀 합의 전 로컬 검증용 임시값이다. 재발송 간격 60초, 시간당 발송 5회, 잘못된 인증번호 5회 뒤 15분 잠금. 인증번호 유효 시간도 명세에 없어 임시 10분이다. 재발송은 실패 횟수를 지우지 않는다. 잠금 중에는 올바른 인증번호도 거절한다. 10분 코드는 15분 잠금이 끝나는 시점보다 먼저 만료된다. 잠금 해제 후 프론트는 새 번호를 다시 받아 확인해야 한다. 다른 용도는 아직 제한하지 않는다.

인증번호 발송 응답 `201`에는 `verificationToken`이 없다. 확인 성공 응답 `200`의 `verificationToken`만 최종 `POST /api/v1/auth/signup` 요청에 넣는다. 발송 응답 값을 가입 요청에 넣지 않는다.

중복 이메일은 `409` / `4009`다. 409 내부 코드 대역이 정해지기 전의 임시 번호다. 이메일 가입은 닉네임을 받지 않는다. 서버가 만든 닉네임이 기존 값과 충돌하면 새 후보로 제한된 횟수만큼 다시 저장하고, 가입 응답에는 저장된 닉네임을 넣는다. `409` / `4010`은 이 요청의 응답이 아니다.

가입이 성공한 뒤 화면 목표는 자동 로그인된 상태로 메인(`/`)에 가는 것이다. 이번 응답은 저장된 프로필만 반환한다. 로그인 인증 발급은 이슈 #6을 연결하는 후속 작업이다.

`MAIL_HOST`가 있으면 `SmtpEmailSender`가 SMTP로 인증번호를 보낸다. 없으면 `UnconfiguredEmailSender`가 실패하고 챌린지는 롤백된다. 계정을 쓰는 Dev SMTP는 `MAIL_SMTP_STARTTLS=true`가 필수다. Dev SMTP 호스트, 포트, 계정, 발신 주소와 Config Client 연결은 아직 없다.

신규 이메일 가입 비밀번호는 10~20자이며 숫자, 영문 대문자, 영문 소문자, 특수문자(`! ~ - * ^`) 중 3종류 이상이어야 한다. 규칙에 맞지 않으면 해시하기 전에 `400` / `4013`이다. UTF-8 기준 72바이트를 넘으면 해시하기 전에 `400` / `4011`이다. 이 규칙은 로그인, 비밀번호 변경, 재설정에 적용하지 않는다. 공개 이메일 인증은 `SIGNUP`만 처리한다.

확인과 가입은 앞뒤 공백을 뺀 요청 이메일이 발송 때 저장한 주소와 같을 때만 받는다. DB가 대소문자를 같게 보아도 다른 철자는 거절한다. 이메일을 전부 소문자로 바꾸거나 collation을 바꾸지 않는다. 회원 중복 검사와 저장은 그 발송 주소를 쓴다.

## Swagger에서 가입하는 순서

로컬에서 바로 보려면 README의 `bash scripts/run-signup-local.sh`를 실행한다. 준비되면 스크립트가 백엔드 기본 URL, Swagger URL, Mailpit 수신함 URL을 출력한다. 아래 화면은 그 주소로 연다. SMTP 포트는 앱이 인증번호를 보내는 포트이고, 수신함 화면 포트와 다르다.

수동으로 `local` 프로필을 띄운 경우의 기본 화면은 Swagger `http://127.0.0.1:8080/swagger-ui.html`, 수신함 `http://127.0.0.1:8025`다. 이때도 SMTP 포트와 수신함 화면 포트는 다르다.

순서는 실제 필수 약관 ID, 발송 `201`, 메일 수신, 확인 `200`과 `verificationToken`, 가입 `201`이다. 화면의 Example Value는 스키마로 만든 예시이고, Execute 뒤 Server response가 이번 호출의 결과다. 약관 ID와 증표는 Server response에서 복사한다. Example Value에 있는 값을 다음 단계에 넣지 않는다.

이메일 인증 요청에는 이름이 있는 예시 두 개가 있다. `발송`은 `email`과 `purpose: SIGNUP`만 있고, `확인`은 같은 주소에 `verificationCode`가 있다. 기본 예시는 `SIGNUP`이다. `PASSWORD_RESET` 예시를 실행하지 않는다.

① `GET /api/v1/terms`를 열고 Execute 한다. Example Value가 아니라 Server response를 본다. 기대 상태는 `200`이고 약관은 4건이다. 그 응답에서 `required`가 `true`인 필수 약관 3개의 `termsId`를 복사한다. 다음 단계에 가져갈 값은 그 3개의 `termsId`다.

② `POST /api/v1/email/verifications`에서 예시 `발송`을 고른다. `email`과 `purpose: SIGNUP`만 보내고 Execute 한다. `verificationCode`는 넣지 않는다. 기대 상태는 `201`이다. Server response에는 `expiresAt`이 있고 `verificationToken`은 없다. 이 응답을 가입 요청에 넣지 않는다. 스크립트가 출력한 Mailpit 수신함 URL에서 같은 주소로 온 6자리 번호를 확인한다. 수동 실행의 수신함은 `http://127.0.0.1:8025`다. 다음 단계에 가져갈 값은 그 번호다.

③ 같은 URL에 예시 `확인`으로 같은 `email`, `SIGNUP`, Mailpit의 `verificationCode`를 다시 보낸다. 기대 상태는 `200`이다. Server response의 `verificationToken`만 복사한다. 발송 `201`에는 이 필드가 없다.

④ `POST /api/v1/auth/signup`에 같은 `email`, ③의 `verificationToken`, 비밀번호, `preferredLanguage`, ①의 필수 약관 3건을 보낸다. `nickname`은 요청에 넣지 않는다. 기대 상태는 `201`이다. Server response의 `nickname`이 서버가 만든 값이다. 비밀번호와 증표는 응답에 없다.

`429`도 성공 본문이 아니다. `timestamp`, `status`, `code`, `message` 오류 형식이다.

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

발송 응답 `201`에는 `verificationToken`이 없다. 이 값을 가입 요청에 넣지 않는다.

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

이 `200` 응답의 `verificationToken`을 최종 가입 요청에 넣는다. `SIGNUP`이 아닌 용도의 확인 성공에는 `verificationToken`을 넣지 않는다. 재발송은 확인 전에 같은 발송 요청을 다시 호출한다. 가입은 마지막으로 확인한 증표만 인정한다.

## 회원가입

`POST /api/v1/auth/signup`

요청

```json
{
  "email": "user@example.com",
  "verificationToken": "example-verification-token",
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
  "nickname": "k3m9p2q8r1ab",
  "profileImageKey": null,
  "preferredLanguage": "ko",
  "status": "ACTIVE",
  "emailVerifiedAt": "2026-11-29T20:01:00"
}
```

`nickname`은 서버가 저장한 값이다. 요청에 닉네임을 넣지 않는다. 비밀번호와 증표는 응답에 없다. 마케팅 약관(`a1000001-0000-4000-8000-000000000004`)은 선택이다.

## 실패

어느 단계인지 먼저 본다. 공통 필드는 `timestamp`, `status`, `code`, `message`다. `429`도 이 형식이다.

- ② 이전, `purpose`가 `PASSWORD_RESET`, `PASSWORD_CHANGE`, `WITHDRAW`: `400` / `4012`. 메일을 보내지 않고 챌린지도 만들지 않는다.
- ③에서 `verificationCode`가 빈 문자열이나 공백: `400` / `4007`. 메일을 보내지 않고 새 챌린지를 만들지 않는다. 기존 챌린지와 이미 발급한 가입 증표는 그대로다.
- ③에서 발송 이력 없는 주소, 또는 발송 주소와 철자가 다른 주소: `400` / `4008`. 증표를 주지 않는다. 제한 행과 챌린지 행을 새로 만들지 않는다.
- ④에서 증표 누락·불일치, 발송 주소와 다른 이메일: `400` / `4004`. 회원을 만들지 않고 증표를 소비하지 않는다.
- ④에서 증표 만료: `400` / `4005`. 회원을 만들지 않는다.
- ④에서 필수 약관이 빠지거나 `agreed`가 `true`가 아님: `400` / `4001`. 회원을 만들지 않는다. `agreements`가 비어 있으면 그 전에 요청 검증 `400`이다.
- ② 재발송이 60초 안: `429` / `9000`. 시간당 5회 초과: `429` / `9001`. 잘못된 번호 5회 뒤 잠금: `429` / `9002`.
- DB 또는 SMTP 설정: 위 비즈니스 코드가 아니다. `standalone`으로 실행하면 Swagger는 열려도 DB 연결이 없다. `DB_PASSWORD`가 없으면 `local` 프로필이 기동하지 않는다. `MAIL_HOST`가 없으면 ②에서 발송이 실패하고 챌린지는 롤백된다. Mailpit가 꺼져 있으면 메일이 도착하지 않는다.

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
- 중복 이메일: `409` / `4009`. 회원은 추가로 저장되지 않는다. 409 내부 코드 대역 합의 전의 임시 번호다.
- 생성한 닉네임이 이미 있으면 그 저장은 롤백하고 새 닉네임으로 다시 저장한다. 재시도는 롤백이 끝난 뒤의 새 트랜잭션에서만 한다. 응답 닉네임과 DB 닉네임은 같다.
- 비밀번호가 10~20자가 아니거나, 숫자·영문 대문자·영문 소문자·특수문자 중 3종류 미만이거나, `! ~ - * ^` 이외의 문자가 있으면 `400` / `4013`. 회원은 저장되지 않는다.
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
