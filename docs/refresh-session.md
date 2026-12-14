# 리프레시 세션

회원 서비스는 쿠키를 만들지 않는다. Next.js 서버가 응답 헤더를 읽어 HttpOnly 쿠키를 다룬다.

## 응답

이메일 로그인 `POST /api/v1/auth/login`, Google 로그인 `POST /api/v1/auth/social/login`, 갱신 `POST /api/v1/auth/refresh`의 성공 응답은 같다.

- 본문: 기존 회원 프로필. `userId`, `email`, `nickname`, `profileImageKey`, `preferredLanguage`, `status`, `emailVerifiedAt`. 토큰 필드는 없다.
- `Authorization: Bearer <accessToken>`: 기존 HS256 액세스 JWT. `sub`는 회원 UUID다.
- `X-Refresh-Token`: 현재 로그인 세션의 리프레시 토큰. 암호학적으로 안전한 랜덤 값이다.
- `Cache-Control: no-store`
- `Pragma: no-cache`

Next.js 서버는 위 세 응답에서 `Authorization`과 `X-Refresh-Token`을 읽어 기존 쿠키를 설정하거나 교체한다. 브라우저 스크립트가 리프레시 토큰을 읽도록 이 서비스는 `Access-Control-Expose-Headers`에 넣지 않는다.

## 갱신

`POST /api/v1/auth/refresh`

- 요청 헤더: `X-Refresh-Token`
- 액세스 JWT가 없거나 만료되어도 호출할 수 있다. 회원 서비스가 리프레시 토큰, 세션, 회원 상태를 검증한다.
- 성공하면 새 액세스 JWT와 새 리프레시 토큰을 주고 이전 리프레시 토큰을 그 트랜잭션에서 소진한다.
- 같은 토큰으로 동시에 두 번 성공하지 못한다. 소진된 토큰을 다시 쓰면 그 로그인 세션을 폐기하고 `401`/`4105`다. 이 폐기는 401 응답에서 롤백되지 않는다.
- 절대 만료가 지났으면 `401`/`4104`다. 갱신은 로그인 때 정한 만료 시각을 늘리지 않는다. 기본은 14일이다.
- 정지는 `401`/`4101`, 탈퇴는 `401`/`4102`다.
- 없거나 폐기된 토큰은 `401`/`4105`다.

동시에 여러 API가 만료를 만나면 같은 세션의 갱신은 한 번만 실행한다. 나머지 요청은 그 결과를 기다린다. 두 번 호출하면 세션이 폐기된다.

## 로그아웃

`POST /api/v1/auth/logout`

- 요청 헤더: `X-Refresh-Token`
- 그 토큰의 현재 세션만 폐기한다. 다른 기기 세션은 유지한다.
- 헤더가 없거나, 이미 폐기됐거나, 같은 요청을 다시 보내도 `204`다.
- 쿠키를 지우기 전에 이 API를 호출한다. 성공하면 쿠키를 지우고 헤더와 마이페이지의 로그인 표시를 정리한다.
- 서버 호출이 실패하면 쿠키와 화면의 로그인 상태를 유지하고, 로그아웃이 끝나지 않았음을 보여 다시 시도하게 한다.
- 이미 발급된 액세스 JWT는 만료 시각까지 서명상 유효하다. 폐기 목록은 없다. 서버가 채팅 소켓을 끊지도 않는다.

## 비밀번호와 탈퇴

비밀번호 변경, 비밀번호 재설정, 회원 탈퇴가 성공하면 그 회원의 리프레시 세션을 모두 폐기한다. 실패한 변경이나 탈퇴는 세션을 바꾸지 않는다. 비밀번호를 바꾼 뒤에도 이미 받은 액세스 JWT는 만료까지 보호 API에 쓸 수 있다. 탈퇴한 회원의 액세스 JWT는 회원 상태 때문에 `401`/`4102`다.

## Gateway

`POST /api/v1/auth/refresh`와 `POST /api/v1/auth/logout`은 유효한 액세스 토큰 없이 회원 서비스에 도달해야 한다. 현재 Gateway 공개 POST 목록에는 이 두 경로가 없다. Gateway를 경유하면 만료된 액세스 토큰만 가진 갱신과 로그아웃이 회원 서비스에 도착하기 전에 거절될 수 있다. 이번 회원 서비스 PR은 Gateway를 수정하지 않는다. 별도 Gateway PR에서 두 POST만 공개 경로로 추가해야 한다.

## DB

`ddl-auto`는 `validate`다. 워크플로는 SQL을 실행하지 않는다. 이미 테이블이 있는 Dev DB에는 배포 전에 `docs/sql/member-login-session.sql`만 적용한다. `member-init.sql`은 다시 실행하지 않는다. 테이블이 없으면 앱이 기동하지 못한다.
