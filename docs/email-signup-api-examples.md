# 이메일 가입 증표 예시

이메일 가입 요청·응답은 이 문서와 `docs/api-specification-fixed.csv`의 회원가입 행을 맞춘다. 이메일 인증 행은 `SIGNUP`, `PASSWORD_RESET`, `PASSWORD_CHANGE`의 발송·확인 예시를 같이 둔다.

약관 HTML 게시는 후속이다. `docs/sql/member-schema.sql`은 설계 추출본으로 유지하고 실행하지 않는다. 빈 스키마에 한 번 실행하는 파일은 `docs/sql/member-init.sql`이다. DB에는 약관 메타데이터와 HTML 주소(`content_url`)를 저장하고 `GET /api/v1/terms`는 `contentUrl`을 반환한다. 가입은 필수 약관 동의를 검사한다. 만 14세 항목과 안전결제 약관의 차이는 프론트 확인 사항이다.

시각은 예시 값이다. 증표 원문은 SIGNUP 확인 성공 응답으로만 전달하고, DB와 로그에는 해시만 남긴다.

발송·확인 횟수 제한은 이메일과 용도마다 적용한다. 아래 수는 팀 합의 전 로컬 검증용 임시값이다. 재발송 간격 60초, 시간당 발송 5회, 잘못된 인증번호 5회 뒤 15분 잠금. 인증번호 유효 시간도 명세에 없어 임시 10분이다. 재발송은 실패 횟수를 지우지 않는다. 잠금 중에는 올바른 인증번호도 거절한다. 10분 코드는 15분 잠금이 끝나는 시점보다 먼저 만료된다. 잠금 해제 후 프론트는 새 번호를 다시 받아 확인해야 한다.

인증번호 발송 응답 `201`에는 `verificationToken`이 없다. 확인 성공 응답 `200`의 `verificationToken`만 최종 `POST /api/v1/auth/signup` 요청에 넣는다. 발송 응답 값을 가입 요청에 넣지 않는다.

중복 이메일은 `409` / `4009`다. 409 내부 코드 대역이 정해지기 전의 임시 번호다. 이메일 가입은 닉네임을 받지 않는다. 서버가 만든 닉네임이 기존 값과 충돌하면 새 후보로 제한된 횟수만큼 다시 저장하고, 가입 응답에는 저장된 닉네임을 넣는다. `409` / `4010`은 이 요청의 응답이 아니다.

가입이 성공한 뒤 화면 목표는 자동 로그인된 상태로 메인(`/`)에 가는 것이다. 이번 응답은 저장된 프로필만 반환한다. 로그인 인증 발급은 이슈 #6을 연결하는 후속 작업이다.

`MAIL_HOST`가 있으면 `SmtpEmailSender`가 SMTP로 인증번호를 보낸다. 없으면 `UnconfiguredEmailSender`가 실패하고 챌린지는 롤백된다. 계정을 쓰는 SMTP는 `smtp.gmail.com:587`과 `MAIL_SMTP_STARTTLS=true`다. 발신 계정, 발신 주소, 앱 비밀번호는 환경마다 주입한다. 이 저장소에는 Config Server 클라이언트가 없고, 배포 값은 GitHub Actions Secret을 컨테이너 환경변수로 넣는다.

가입·재설정·변경의 새 비밀번호는 10~20자이며 숫자, 영문 대문자, 영문 소문자, 특수문자(`! ~ - * ^`) 중 3종류 이상이어야 한다. 규칙에 맞지 않으면 해시하기 전에 `400` / `4013`이다. UTF-8 기준 72바이트를 넘으면 해시하기 전에 `400` / `4011`이다. 로그인과 변경의 현재 비밀번호에는 이 규칙을 적용하지 않는다. 공개 이메일 인증은 `SIGNUP`, `SOCIAL_SIGNUP`, `PASSWORD_RESET`, `PASSWORD_CHANGE`, `WITHDRAW`를 처리한다. `SIGNUP`과 `SOCIAL_SIGNUP` 증표는 서로 쓸 수 없다.

확인과 가입은 앞뒤 공백을 뺀 요청 이메일이 발송 때 저장한 주소와 같을 때만 받는다. DB가 대소문자를 같게 보아도 다른 철자는 거절한다. 이메일을 전부 소문자로 바꾸거나 collation을 바꾸지 않는다. 회원 중복 검사와 저장은 그 발송 주소를 쓴다.

## Swagger에서 가입하는 순서

[README의 회원 앱만 켜서 테스트](../README.md#회원-앱만-켜서-테스트)대로 이미 초기 SQL이 적용된 스키마에 `local` 프로필로 앱을 한 번 띄운다. Swagger 주소는 앱 로그 `Tomcat started on port`의 포트다. `http://127.0.0.1:<port>/swagger-ui.html` 이다. 인증 메일은 Gmail SMTP `smtp.gmail.com:587`로 발송 요청에 입력한 주소의 실제 이메일함에 도착한다. 발신 주소와 앱 비밀번호는 IDE 실행 설정 또는 셸 환경변수에만 두고, 이 문서와 Swagger 예시에 적지 않는다.

요청 순서는 `1. 인증번호 발송`, `2. 인증번호 확인`, `3. 최종 가입`이다. 이메일 인증의 기본 예시는 `1. 인증번호 발송`이다. 두 예시 모두 `email`은 `user@example.com`, `purpose`는 `SIGNUP`이다. `user@example.com`은 예시 값이다. 발송·확인·최종 가입 세 요청의 `email`을 모두 인증 메일을 받을 동일한 주소로 바꾼다.

앱이 떠 있는지는 `GET /api/v1/terms`로 본다. 기대 상태는 `200`이고, `docs/sql/member-init.sql` 시드면 약관 4건이다. 가입 예시의 필수 약관 3개는 그 시드의 SERVICE, PRIVACY, PAYMENT다. 약관 데이터가 다른 환경에서만, Server response에서 `required`가 `true`인 `termsId`로 가입 예시의 `agreements`를 바꾼다. 가입 서비스의 필수 약관 검증은 그대로다.

1. `POST /api/v1/email/verifications`에서 예시 `1. 인증번호 발송`을 고른다. `email`과 `purpose: SIGNUP`만 보내고 Execute 한다. `verificationCode`는 넣지 않는다. 기대 상태는 `201`이다. Server response에는 `expiresAt`이 있고 `verificationToken`은 없다. 이 응답을 가입 요청에 넣지 않는다. 6자리 번호는 이 요청의 `email`로 적은 실제 이메일함에서 확인한다.

2. 같은 URL에서 예시 `2. 인증번호 확인`을 고른다. 같은 `email`, `SIGNUP`을 유지하고, `verificationCode`만 이메일함에서 받은 6자리로 바꾼 뒤 보낸다. 기대 상태는 `200`이다. Server response의 `verificationToken`만 복사한다. 발송 `201`에는 이 필드가 없다.

3. `POST /api/v1/auth/signup`에서 예시 `3. 최종 가입`을 고른다. `email`은 발송·확인에 사용한 실제 수신 주소로 바꾼다. 테스트 비밀번호와 `preferredLanguage: ko`, 필수 약관 3건은 예시에 들어 있다. `verificationToken`은 2번의 확인 `200` 응답 값으로 바꾼다. `nickname`은 넣지 않는다. 기대 상태는 `201`이다. Server response의 `nickname`이 서버가 만든 값이다. 비밀번호와 증표는 응답에 없다.

`429`도 성공 본문이 아니다. `timestamp`, `status`, `code`, `message` 오류 형식이다.

## 1. 인증번호 발송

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

## 2. 인증번호 확인

`POST /api/v1/email/verifications`

요청

```json
{
  "email": "user@example.com",
  "purpose": "SIGNUP",
  "verificationCode": "123456"
}
```

`123456`은 자리표시자다. 발송한 주소의 실제 이메일함에서 받은 6자리로 바꾼다. 받은 번호는 이 문서에 적지 않는다.

응답 `200`

```json
{
  "email": "user@example.com",
  "purpose": "SIGNUP",
  "expiresAt": "2026-11-29T20:10:00",
  "verificationToken": "example-verification-token"
}
```

이 `200` 응답의 `verificationToken`을 최종 가입 요청에 넣는다. `PASSWORD_RESET`과 `PASSWORD_CHANGE` 확인 200도 같은 필드에 용도별 증표를 준다. 그 값은 재설정 POST와 변경 PATCH에만 넣는다. 발송 `201`에는 `verificationToken`이 없다. `verificationCode`는 확인 요청에만 넣는다. 재발송은 확인 전에 같은 발송 요청을 다시 호출한다. 가입은 마지막으로 확인한 증표만 인정한다.

## 3. 최종 가입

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

`nickname`은 서버가 저장한 값이다. 요청에 닉네임을 넣지 않는다. 비밀번호와 증표는 응답에 없다. 요청의 `email`, 테스트 비밀번호 `Password123!`, `preferredLanguage`는 발송·확인 예시와 같이 둔다. `verificationToken`의 `example-verification-token`만 확인 200에서 받은 값으로 바꾼다. 실제 증표는 이 문서에 적지 않는다.

`agreements` 3건은 `docs/sql/member-init.sql` 시드의 필수 약관이다. `a1000001-0000-4000-8000-000000000001`은 SERVICE, `a1000001-0000-4000-8000-000000000002`는 PRIVACY, `a1000001-0000-4000-8000-000000000003`은 PAYMENT이고 `agreed`는 `true`다. 마케팅 약관(`a1000001-0000-4000-8000-000000000004`)은 선택이다. 약관 데이터가 다른 환경에서는 `GET /api/v1/terms` Server response에서 `required`가 `true`인 `termsId`를 넣는다. 가입 서비스는 그 환경의 필수 약관이 빠지거나 `agreed`가 `true`가 아니면 저장하지 않는다.

## 실패

어느 단계인지 먼저 본다. 공통 필드는 `timestamp`, `status`, `code`, `message`다. `429`도 이 형식이다.

- `SOCIAL_SIGNUP`, `PASSWORD_RESET`, `PASSWORD_CHANGE`, `WITHDRAW`도 같은 발송 201과 확인 200을 쓴다. 확인 요청에만 `verificationCode`가 있고, 확인 200에만 `verificationToken`이 있다. 그 증표는 그 용도로만 한 번 쓸 수 있다. `SIGNUP`과 `SOCIAL_SIGNUP` 증표는 서로 쓸 수 없다. `SIGNUP` 증표를 재설정이나 변경에 쓰면 `400` / `4004`다. `PASSWORD_RESET`과 `PASSWORD_CHANGE`를 서로 바꿔 써도 `400` / `4004`다. 가입 요청 예시는 `SIGNUP`이고, 재설정·변경 Swagger 순서는 `docs/email-login-access.md`에 있다.
- 2번에서 `verificationCode`가 빈 문자열이나 공백: `400` / `4007`. 메일을 보내지 않고 새 챌린지를 만들지 않는다. 기존 챌린지와 이미 발급한 가입 증표는 그대로다.
- 2번에서 발송 이력 없는 주소, 또는 발송 주소와 철자가 다른 주소: `400` / `4008`. 증표를 주지 않는다. 제한 행과 챌린지 행을 새로 만들지 않는다.
- 3번에서 증표 누락·불일치, 발송 주소와 다른 이메일: `400` / `4004`. 회원을 만들지 않고 증표를 소비하지 않는다.
- 3번에서 증표 만료: `400` / `4005`. 회원을 만들지 않는다.
- 3번에서 필수 약관이 빠지거나 `agreed`가 `true`가 아님: `400` / `4001`. 회원을 만들지 않는다. `agreements`가 비어 있으면 그 전에 요청 검증 `400`이다.
- 1번 재발송이 60초 안: `429` / `9000`. 시간당 5회 초과: `429` / `9001`. 잘못된 번호 5회 뒤 잠금: `429` / `9002`.
- DB 또는 SMTP 설정: 위 비즈니스 코드가 아니다. `DB_PASSWORD`가 없으면 `local` 프로필이 기동하지 않는다. `MAIL_HOST`가 없으면 ②에서 발송이 실패하고 챌린지는 롤백된다. 메일은 발송 요청에 입력한 주소의 실제 이메일함에서 확인한다. `standalone`은 DB 없는 테스트 프로필이다.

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
- 지원하지 않는 `purpose`는 `400` / `4012`이고 메일을 보내지 않는다. `SIGNUP`, `SOCIAL_SIGNUP`, `PASSWORD_RESET`, `PASSWORD_CHANGE`, `WITHDRAW`는 여기 해당하지 않는다.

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
