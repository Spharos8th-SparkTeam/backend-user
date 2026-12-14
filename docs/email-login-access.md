# 이메일 로그인 접근

공유 명세의 로그인 200 본문은 공통 프로필이다. 토큰 전달 방식은 명세에 없다. 이 브랜치의 1차 연동은 응답 헤더 `Authorization: Bearer <accessToken>`이다. 쿠키는 쓰지 않는다. Dev/Prod 키 기본값은 두지 않는다.

가입 `201`은 계정 생성이다. 로그인 토큰은 그 응답에 없다. 토큰은 별도 `POST /api/v1/auth/login` `200`의 `Authorization`과 `X-Refresh-Token` 헤더로 받는다. 갱신과 로그아웃 계약은 `docs/refresh-session.md`다.

## 로컬 Swagger

일반 실행은 README의 IDE Run 또는 Gradle `bootRun`이다. 테이블이 있는 스키마에는 `docs/sql/member-init.sql`을 다시 적용하지 않는다. DB, SMTP, JWT는 그 한 번의 실행에 함께 둔다. `JWT_ISSUER`는 기동 포트와 무관하다. Swagger 주소는 로그의 `Tomcat started on port` 포트다. 키와 앱 비밀번호는 화면, 로그, 저장소에 남기지 않는다.

1. README의 실행으로 앱을 켠다. 로그의 `Tomcat started on port` 포트로 Swagger를 연다.
2. 테스트 계정이 없으면 README 순서대로 가입 `201`을 만들고, 있으면 그 계정을 쓴다. 가입 `201`은 계정 생성이다.
3. `POST /api/v1/auth/login`에서 `200`을 확인한다.
4. 실제 Server response의 `Authorization` 헤더와 본문 `userId`를 확인한다. 토큰 알고리즘은 `HS256`이다.
5. Swagger Authorize에는 토큰 문자열만 넣는다. 로그인에서 받은 `userId`로 `GET /api/v1/users/{userId}`를 실행하면 `200`이다.
6. 같은 Bearer로 `GET /api/v1/users/{userId}/address`를 확인한다. 배송지가 없으면 빈 목록 `200`이다.
7. 토큰 없이 조회하면 `401`이다. 유효한 토큰으로 다른 회원 UUID를 조회하면 `403`이다. 만료, 다른 비밀값, 기존 RS256 토큰은 `401`이다.

Swagger Authorize에는 `Bearer`를 붙이지 않는다. Swagger가 헤더에 `Bearer`를 한 번 붙인다. 프론트와 curl의 `Authorization`에는 `Bearer`를 한 번만 붙인다.

## Swagger에서 비밀번호 재설정·변경

이메일 인증 `POST /api/v1/email/verifications`에서 용도별 예시를 고른다. 발송 예시에는 `email`과 `purpose`만 있다. `verificationCode`는 확인 요청에만 넣고, `123456`은 자리표시자다. 발송 `201`에는 `verificationToken`이 없다. 확인 `200`의 `verificationToken`만 다음 요청에 넣는다.

재설정은 로그인하지 않는다. Authorize를 비운다.

1. 예시 `PASSWORD_RESET 발송`을 보낸다. 기대는 `201`이고 `verificationToken`은 없다.
2. 예시 `PASSWORD_RESET 확인`에서 `verificationCode`만 이메일함의 6자리로 바꾼다. 기대는 `200`이고 `verificationToken`이 있다.
3. `POST /api/v1/auth/password/reset` 예시 `비밀번호 재설정`을 고른다. 필드는 `email`, `verificationToken`, `password`다. `password`가 새 비밀번호다. `verificationToken`만 2번의 값으로 바꾼다. 기대는 `204`다.

`SIGNUP` 증표나 `PASSWORD_CHANGE` 증표, 다른 이메일은 `400`/`4004`다. 없는 계정, 정지, 탈퇴는 같은 `401`/`4100`이다. 소셜 전용 회원(member_credential 없음)은 비밀번호 재설정·변경 대상이 아니며 같은 `401`/`4100`이다. 새 비밀번호 규칙 불일치는 `400`/`4013`이고 증표는 남아서 같은 값으로 다시 보낼 수 있다.

변경은 로그인 `200`의 토큰이 필요하다. Swagger Authorize에는 Bearer를 뺀 토큰만 넣는다.

1. 예시 `PASSWORD_CHANGE 발송`은 `201`이고 증표가 없다.
2. 예시 `PASSWORD_CHANGE 확인`은 `verificationCode`를 넣고 `200`의 `verificationToken`을 받는다.
3. `PATCH /api/v1/auth/password` 예시 `비밀번호 변경`을 고른다. 필드는 `currentPassword`, `verificationToken`, `password`다. `currentPassword`는 현재 비밀번호, `password`는 새 비밀번호, `verificationToken`은 2번의 값이다. 기대는 `204`다.

다른 용도 증표와 이메일 불일치는 `400`/`4004`다. 틀린 현재 비밀번호는 `401`/`4100`이고 해시와 증표는 남는다. 정지 `401`/`4101`, 탈퇴 `401`/`4102`는 로그인과 같다. `PASSWORD_RESET` 증표는 변경에 쓰지 않는다.

## 재설정 뒤 기존 토큰

비밀번호를 바꾼 뒤 이미 발급한 액세스 토큰을 바로 버리는 범위는 정하지 않았다. 이 변경은 토큰을 폐기하지 않는다. `passwordChangedAt`은 자격 증명에 저장만 한다.

회원 API 검증은 HS256 서명, `iss`, `aud`, `exp`, `sub`다. 발급 시각과 `passwordChangedAt`은 비교하지 않는다. 회원 서비스만 막으려면 보호 API에서 토큰 `iat`가 `passwordChangedAt` 이후인지 보면 된다. 그 검사는 회원 서비스로 들어오는 요청만 거절한다.

Gateway는 서명, `exp`, UUID인 `sub`, 설정된 `iss`와 `aud`를 본다. 회원 토큰에는 `jti`가 없어서 폐기 목록을 타지 않는다. 전체 서비스를 막으려면 Gateway가 같은 시각 비교를 하거나, 토큰에 `jti`를 넣어 비밀번호 변경 때 폐기 목록에 올려야 한다. 다른 서비스가 액세스 토큰을 직접 검증하면 그 검증에도 같은 조건이 필요하다. Gateway 저장소는 이번 회원 변경에 넣지 않는다.

## 프론트

`POST /api/v1/auth/login`

```json
{
  "email": "user@example.com",
  "password": "Password123!"
}
```

성공 `200` 본문은 공통 프로필이다. 토큰과 비밀번호는 본문에 없다.

```json
{
  "userId": "11111111-1111-4111-8111-111111111111",
  "email": "user@example.com",
  "nickname": "respark",
  "profileImageKey": null,
  "preferredLanguage": "ko",
  "status": "ACTIVE",
  "emailVerifiedAt": "2026-11-30T12:00:00"
}
```

같은 응답의 `Authorization` 헤더 값이 액세스 토큰이다.

```http
Authorization: Bearer <accessToken>
```

프론트는 이 헤더 값 전체를 저장하고, 다음 요청의 `Authorization` 헤더에 그대로 넣는다. `Bearer`를 한 번 더 붙이지 않는다.

```http
GET /api/v1/users/11111111-1111-4111-8111-111111111111
Authorization: Bearer <accessToken>
```

`userId`는 로그인 본문의 `userId`다. 토큰의 `sub`와 경로가 같으면 `200` 프로필이다.

틀린 비밀번호, 없는 회원, 자격 증명이 없으면 `401`/`4100`이다. 정지 `401`/`4101`, 탈퇴 `401`/`4102`다. 이 응답에는 `Authorization`이 없다. 탈퇴 뒤에 남아 있는 액세스 토큰으로 보호 API를 호출해도 `401`/`4102`다. 토큰 서명을 저장소에서 지우지는 않는다.

토큰이 없거나 만료되었거나 서명이 틀리면 본인 조회는 `401`이다. 코드는 없음 `4103`, 만료 `4104`, 그 외 검증 실패 `4105`다. 다른 회원이면 `403`/`4300`이다. 관리자 조회는 `403`/`4301`이다. 403 코드 대역은 합의 전 임시 번호라 공유 명세에는 넣지 않는다. 회원 수정·탈퇴, 배송지, 정산 계좌도 같은 `Authorization` 값이 필요하고, 경로의 회원 UUID가 토큰과 같아야 한다. `POST`/`GET /account`는 계좌를 저장하지 않는다. 리프레시와 로그아웃은 `docs/refresh-session.md`를 따른다. 기존 액세스 JWT는 만료까지 유효하다.

다른 출처의 브라우저가 로그인 응답 헤더를 읽으려면, 브라우저에 닿는 응답에 아래가 필요하다. 이 서비스는 CORS 헤더를 붙이지 않는다. Gateway 수정 전에도 회원 서비스의 로그인 응답에는 `Authorization`이 있다.

```http
Access-Control-Allow-Origin: https://<frontend-origin>
Access-Control-Allow-Headers: Authorization, Content-Type
Access-Control-Expose-Headers: Authorization
Access-Control-Allow-Methods: GET, POST, PATCH, DELETE, OPTIONS
```

`Authorization`은 단순 요청 헤더가 아니라서 사전 요청이 난다. 응답 헤더를 스크립트에서 읽으려면 `Access-Control-Expose-Headers`에 `Authorization`이 있어야 한다. 와일드카드 출처와 자격 증명 쿠키를 같이 쓰지 않는다. 이번 전달은 쿠키가 아니다.

## Gateway

- 서비스 이름: `user-service`
- 회원 서비스 공개 경로: `GET /api/v1/terms`, `POST /api/v1/email/verifications`, `POST /api/v1/auth/signup`, `POST /api/v1/auth/login`, `POST /api/v1/auth/social/signup`, `POST /api/v1/auth/social/login`, `POST /api/v1/auth/password/reset`. 비밀번호 API 중 비로그인 공개는 재설정 POST뿐이다. Google 소셜 가입·로그인도 로그인 전에 연다.
- `PATCH /api/v1/auth/password`는 회원 서비스의 보호 경로다. Bearer, 현재 비밀번호, `PASSWORD_CHANGE` 증표가 모두 필요하다.
- Gateway `main`의 공개 POST에는 `POST /api/v1/auth/password/reset`이 있다. `POST /api/v1/auth/social/login`과 `POST /api/v1/auth/social/signup`은 아직 없다. 소셜 두 POST는 Gateway 저장소의 별도 변경이다. 그 변경이 배포되기 전에는 Gateway가 회원 서비스에 도달하기 전에 `401` `UNAUTHORIZED`를 반환한다. Gateway에서도 `PATCH /api/v1/auth/password`는 보호 경로로 둔다. Client Secret은 넣지 않는다.
- `/api/v1/auth/**` 전체는 공개가 아니다. 비밀번호 재설정은 로그인 없이 `PASSWORD_RESET` 확인 200의 증표로 연다. 증표는 이메일·용도가 같아야 하고 성공 시 한 번만 쓴다. 없는 계정·정지·탈퇴는 같은 `401`/`4100`이다.
- 회원 서비스가 검증하는 경로: `GET|HEAD|PATCH|DELETE /api/v1/users/{userId}`, `GET|HEAD|POST /api/v1/users/{userId}/address`, `GET|HEAD|PATCH|DELETE /api/v1/users/{userId}/address/{addressId}`, `GET|HEAD|POST /api/v1/users/{userId}/account`, `GET|HEAD /api/v1/users/{userId}/payout-account/status`, `POST /api/v1/users/{userId}/payout-account/onboarding-link`, `POST /api/v1/users/{userId}/payout-account/sync`, `POST /api/v1/users/{userId}/payout-accounts`, `GET|HEAD /api/v1/users/{userId}/payout-accounts`, `GET|HEAD /api/v1/users/{userId}/payout-accounts/{accountId}`, `PUT /api/v1/users/{userId}/payout-accounts/{accountId}/default`, `DELETE /api/v1/users/{userId}/payout-accounts/{accountId}`
- 프론트·구매 연동은 `payout-account`와 `payout-accounts`만 쓴다. `POST`/`GET /account`는 본인 호출이어도 `410`/`4018`이고 계좌를 만들지 않는다. 계좌번호는 읽지 않는다. 프론트 순서는 `ONBOARD` 링크의 `url`로 이동하고, 복귀 후 `sync`, 그다음 `GET payout-accounts`다. 구매·정산에 넘길 `accountId`는 `sync` 성공 후에만 있다. 완료 후 `ONBOARD`는 `409`/`4019`다. 은행 추가는 `POST /payout-accounts`의 `btok_`다. `UPDATE`는 두 번째 은행을 추가하지 않는다. 구매는 `verificationStatus`가 `VERIFIED`인 `accountId`만 고르고, 정산 전달 필드는 `stripeAccountId`와 `externalAccountId`다. 구매배송의 계좌 상세는 본인 `GET /api/v1/users/{userId}/payout-accounts/{accountId}`다.
- 정산 계좌 Stripe 경로는 로그인한 본인만 호출한다. 브라우저 Bearer를 받고, Gateway가 붙인 `X-Internal-Token`의 회원 UUID와 경로 `userId`가 같을 때만 연다. 헤더가 없으면 Bearer의 회원 UUID와 경로가 같아야 한다. `X-Service-Token`과 서비스 전용 조회 API는 없다. 회원 원장이 없으면 `404`/`4200`이다. 상태 조회는 매핑이 없으면 `200`/`UNREGISTERED`이고 요약 행을 쓰지 않는다. `ONBOARD`는 매핑이 없으면 계정을 만든다. 완료 계정의 `ONBOARD`와 미완료 계정의 `UPDATE`는 `409`/`4019`이다. sync는 매핑이 없으면 `404`/`4201`이다. Stripe 호출 실패나 비밀키·복귀·갱신 주소가 없으면 `502`/`5020`이며 `VERIFIED`로 두지 않는다. 다른 회원은 `403`/`4300`이다. 계좌번호 전체는 저장하지 않는다. 계좌 삭제는 본인 `DELETE /payout-accounts/{accountId}`이고, Stripe 외부 계좌 삭제가 성공한 뒤에만 소프트 삭제한다. Stripe가 거절하면 `502`/`5020`이고 행은 남는다. 본인 상태 응답에는 `acct_`를 넣지 않는다. 목록·단건 요약에는 `acct_`와 `ba_`가 있다.
- `GET|HEAD /api/v1/admin/{userId}`는 관리자 권한 계약이 없어 열지 않는다. 토큰의 역할 값을 추측해 허용하지 않는다.
- `POST /api/v1/auth/refresh`와 `POST /api/v1/auth/logout`은 액세스 JWT 없이 호출한다. 계약은 `docs/refresh-session.md`다. 가입 후 자동 로그인은 없다.
- 로그인 200의 `Authorization` 응답 헤더를 브라우저까지 전달하고, 위 CORS 노출 헤더를 붙인다.
- 알고리즘: `HS256`. Spring Security 검증도 HS256만 허용한다.
- 검증에 넘길 값: 회원 서비스와 같은 `JWT_SECRET_BASE64`, `JWT_ISSUER`, `JWT_AUDIENCE`. 만료는 토큰의 `exp`다.
- `JWT_SECRET_BASE64`는 32바이트 이상 키의 표준 Base64다. 기본 비밀값은 없다.
- 예시 검증: 그 비밀값으로 HS256 서명을 확인하고, `iss`는 `JWT_ISSUER`, `aud`는 `JWT_AUDIENCE`, `exp`는 현재 시각 이후, `sub`는 회원 UUID다.
- Gateway가 토큰을 직접 검증하면 같은 환경의 비밀값과 issuer, audience가 필요하다. 이 저장소는 Gateway 설정과 배포 Secret을 바꾸지 않는다.
- 회원 서비스로 넘기는 내부 토큰 헤더는 `X-Internal-Token`이다. 서명은 HS256이고 `sub`는 로그인 액세스 토큰과 같은 회원 UUID다. 비밀값은 컨테이너 환경변수 `GATEWAY_INTERNAL_TOKEN_SECRET`이며 32바이트 이상 키의 표준 Base64다. Dev의 GitHub Secret 이름은 `GATEWAY_INTERNAL_TOKEN_SECRET_DEV`다. 회원 서비스는 서명과 `sub`만 비교한다. issuer, audience는 내부 토큰에서 보지 않는다.
- 헤더가 없으면 기존 인증으로 확보한 회원 UUID만 사용한다. 직접 호출은 이 경로다. 헤더가 있으면 그 `sub`가 기존 회원 UUID와 같아야 한다. 불일치, 서명 실패, 만료, UUID가 아닌 `sub`는 `401`/`4105`다.
- 공유 Dev의 `Deploy-Dev`는 GitHub Secret `GATEWAY_INTERNAL_TOKEN_SECRET_DEV`를 회원 서비스 컨테이너 환경변수 `GATEWAY_INTERNAL_TOKEN_SECRET`으로 넣는다. 값이 비어 있으면 기존 컨테이너를 지우기 전에 잡이 실패한다. Gateway가 내부 토큰에 서명하는 키와 이 Secret은 같은 값이어야 한다. 값은 저장소, 문서, 로그에 적지 않는다.
- `Deploy-Prod`는 조직 Secret `GATEWAY_INTERNAL_TOKEN_SECRET_PROD`를 컨테이너 환경변수 `GATEWAY_INTERNAL_TOKEN_SECRET`으로 넣는다. 값이 비어 있으면 `docker login`보다 먼저 잡이 실패한다. Prod Gateway가 내부 토큰에 서명하는 키와 이 Secret은 같은 값이어야 한다.
- 전환 후 기존 RS256 토큰은 거절된다. 사용자는 다시 로그인한다.

## 가입 뒤 로그인

가입 `201`은 계정만 만든다. `AuthService.signup`은 토큰을 발급하지 않고, 가입 응답에 `Authorization`을 붙이지 않는다. 프론트는 가입이 성공한 뒤 같은 이메일과 비밀번호로 `POST /api/v1/auth/login`을 한 번 호출한다. Google 소셜 가입 `201`도 토큰을 주지 않는다. 프론트는 같은 Google idToken으로 `POST /api/v1/auth/social/login`을 호출하고, 그 `200`의 `Authorization`과 `X-Refresh-Token`을 다음 요청과 갱신에 쓴다. 계약은 `docs/refresh-session.md`다.

프로필 조회의 DB에 없는 본인 UUID는 아직 번호 없는 서버 오류다. 배송지와 정산 계좌 온보딩은 `404`/`4200`이다. 404 코드 대역은 합의 전이다.
