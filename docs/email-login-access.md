# 이메일 로그인 접근

공유 명세의 로그인 200 본문은 공통 프로필이다. 토큰 전달 방식은 명세에 없다. 이 브랜치의 1차 연동은 응답 헤더 `Authorization: Bearer <accessToken>`이다. 쿠키는 쓰지 않는다. Dev/Prod 키 기본값은 두지 않는다.

가입 `201`은 계정 생성이다. 로그인 토큰은 그 응답에 없다. 토큰은 별도 `POST /api/v1/auth/login` `200`의 `Authorization` 헤더로 받는다. 자동 로그인, 갱신, 로그아웃은 이번 범위 밖이다.

## 로컬 Swagger

저장소 루트에서 실행한다. Windows는 Git Bash, macOS는 터미널, Linux는 bash다. Docker를 먼저 켠다. `.git`이 없어도 되고, 경로에 공백이 있어도 된다.

Windows와 macOS는 Docker Desktop, Linux는 Docker 엔진이 필요하다. 공통으로 Java 17 이상, curl, Gradle Wrapper가 필요하다. macOS는 포트 확인에 `lsof`, Linux는 `ss` 또는 `lsof`가 필요하다. 로그인 명령은 OpenSSL `genpkey`가 필요하고, 없으면 스크립트가 그 OS의 설치 방법을 안내한다.

```bash
bash scripts/run-login-local.sh
```

이미 가입한 계정만 확인할 때는 메일 설정 없이 실행한다.

```bash
bash scripts/run-login-local.sh --login-only
```

앱이 준비되면 백엔드 `http://127.0.0.1:18080`, Swagger `http://127.0.0.1:18080/swagger-ui.html`을 출력한다. 테스트 MySQL은 가입 명령과 같은 `127.0.0.1:13306`이다. 로그인 모드에서만 테스트용 RS256 키를 만든다. 개인키 `JWT_PRIVATE_KEY`는 PKCS#8 PEM(`BEGIN PRIVATE KEY`), 공개키 `JWT_PUBLIC_KEY`는 X.509 PEM(`BEGIN PUBLIC KEY`)이다. `JWT_ISSUER`는 `http://127.0.0.1:18080`, `JWT_AUDIENCE`는 `respark-local`, `JWT_ACCESS_TOKEN_TTL`은 `PT30M`이며 그 실행의 앱 프로세스에만 넘긴다. 키와 Gmail 앱 비밀번호는 화면, 로그, 저장소에 남기지 않는다. OpenSSL이 없으면 시작 전에 그 OS의 설치 방법을 안내한다. 재시작하면 이전 로컬 토큰은 쓸 수 없다.

1. 테스트 계정이 없으면 `bash scripts/run-signup-local.sh`로 만들고, 있으면 그 계정을 쓴다. 가입 `201`은 계정 생성이다.
2. `POST /api/v1/auth/login`에서 `200`을 확인한다.
3. 실제 Server response의 `Authorization` 헤더와 본문 `userId`를 확인한다.
4. Swagger Authorize에는 토큰 문자열만 넣는다. 로그인에서 받은 `userId`로 `GET /api/v1/users/{userId}`를 실행하면 `200`이다.
5. 토큰 없이 조회하면 `401`이다. 유효한 토큰으로 다른 회원 UUID를 조회하면 `403`이다.

Swagger Authorize에는 `Bearer`를 붙이지 않는다. Swagger가 헤더에 `Bearer`를 한 번 붙인다. 프론트와 curl의 `Authorization`에는 `Bearer`를 한 번만 붙인다.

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

틀린 비밀번호, 없는 회원, 자격 증명이 없으면 `401`/`4100`이다. 정지 `401`/`4101`, 탈퇴 `401`/`4102`다. 이 응답에는 `Authorization`이 없다.

토큰이 없거나 만료되었거나 서명이 틀리면 본인 조회는 `401`이다. 코드는 없음 `4103`, 만료 `4104`, 그 외 검증 실패 `4105`다. 다른 회원이면 `403`/`4300`이다. 관리자 조회는 `403`/`4301`이다. 403 코드 대역은 합의 전 임시 번호라 공유 명세에는 넣지 않는다. 회원 수정·탈퇴, 배송지, 정산 계좌도 같은 `Authorization` 값이 필요하고, 경로의 회원 UUID가 토큰과 같아야 한다. 그 기능은 아직 저장하거나 삭제하지 않는다. 새로고침 후 세션 복원, 토큰 갱신, 로그아웃은 연결하지 않았다. 복원할 때는 클라이언트가 가진 같은 `Authorization` 값으로 본인 조회를 호출하면 된다.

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
- 공개 경로: `GET /api/v1/terms`, `POST /api/v1/email/verifications`, `POST /api/v1/auth/signup`, `POST /api/v1/auth/login`
- `/api/v1/auth/**` 전체는 공개가 아니다. 소셜 가입·로그인, 비밀번호 변경·재설정은 토큰 없이 열지 않는다. 비밀번호 재설정의 공개 범위는 재설정 증표와 함께 구현할 때 정한다.
- 회원 서비스가 검증하는 경로: `GET|HEAD|PATCH|DELETE /api/v1/users/{userId}`, `GET|HEAD|POST /api/v1/users/{userId}/address`, `GET|HEAD|PATCH|DELETE /api/v1/users/{userId}/address/{addressId}`, `GET|HEAD|POST /api/v1/users/{userId}/account`
- `GET|HEAD /api/v1/admin/{userId}`는 관리자 권한 계약이 없어 열지 않는다. 토큰의 역할 값을 추측해 허용하지 않는다.
- `POST /api/v1/auth/logout`, 토큰 갱신, 가입 후 자동 로그인은 이 접근 제어에 포함하지 않았다.
- 로그인 200의 `Authorization` 응답 헤더를 브라우저까지 전달하고, 위 CORS 노출 헤더를 붙인다.
- 알고리즘: `RS256`
- 검증에 넘길 값: `JWT_PUBLIC_KEY`(X.509 PEM), `JWT_ISSUER`, `JWT_AUDIENCE`. 만료는 토큰의 `exp`다.
- 예시 검증: 공개키로 RS256 서명을 확인하고, `iss`는 `JWT_ISSUER`, `aud`는 `JWT_AUDIENCE`, `exp`는 현재 시각 이후, `sub`는 회원 UUID다.
- `JWT_PRIVATE_KEY`는 회원 서비스 발급용이다. Gateway에 전달하지 않는다.

## 가입 뒤 로그인

가입 `201`은 계정만 만든다. `AuthService.signup`은 토큰을 발급하지 않고, 가입 응답에 `Authorization`을 붙이지 않는다. 프론트는 가입이 성공한 뒤 같은 이메일과 비밀번호로 `POST /api/v1/auth/login`을 한 번 호출한다. 토큰은 그 로그인 `200`의 `Authorization: Bearer <accessToken>`이다. 갱신과 로그아웃은 연결하지 않았다.

DB에 없는 본인 UUID의 응답 번호는 정하지 않았다. 404 코드 대역이 없어 지금은 번호 없는 서버 오류다.
