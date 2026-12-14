# user-service

ReSpark 회원 서비스다. 회원, 이메일 인증, 약관, 배송지, 정산 계좌, 프로필 카드, 신고, 월간 멤버십, 관리자 계정을 다룬다.

로컬 확인은 기존 MySQL과 MySQL Workbench를 쓴다. 새 접속은 만들지 않는다. 빈 스키마는 `docs/sql/member-init.sql`을 최초 한 번만 적용한다. 옛 `member-schema.sql`만 적용해 `email_verification_limit`이 없는 로컬 스키마는 `docs/sql/email-verification-limit.sql`로 그 테이블만 추가한다. 베이스 테이블이 하나라도 있는 스키마에는 `member-init.sql`을 실행하지 않는다. 테이블이 0개인 스키마는 이름이 `user`여도 한 번 실행한다. 이미 테이블이 있는 Dev `user`에는 다시 실행하지 않는다. 가입용·로그인용 시작 스크립트는 쓰지 않는다.

로컬 확인은 두 절차로 나눈다. DB만 쓰는 기본 확인과 선택 SMTP·JWT는 [환경변수 입력](#환경변수-입력)에 있다. Eureka 등록은 [Eureka 등록까지 테스트](#eureka-등록까지-테스트)다.

- 회원 앱만: 저장소 루트 `.env`와 IDE Run 또는 `bootRun` 한 번이다. `local`은 `dev`를 함께 읽지 않고 Eureka는 기본 꺼짐이다.
- Eureka까지: 같은 앱을 유지한 채 `EUREKA_CLIENT_ENABLED=true`로 다시 실행하고, 로컬 Eureka `http://localhost:8761/eureka/`에 등록된 주소로 약관을 본다. 이 단계에서는 메일과 가입을 반복하지 않는다.

로컬 실행은 기존 MySQL에 빈 회원 DB를 한 번 만든 뒤, IDE 또는 저장소 루트의 Gradle `bootRun`으로 `local` 프로필을 실행한다. Mac과 Windows 모두 같다. 준비물, 입력 위치, Swagger와 Workbench 확인은 아래 실행 방법에 있다. 커스텀 시작 스크립트와 별도 Docker MySQL은 일반 실행 절차가 아니다. 빈 DB는 `docs/sql/member-init.sql`이 `member_social_account`와 `SOCIAL_SIGNUP` 용도를 만든다. 이미 회원 테이블이 있는 로컬 DB는 `docs/sql/member-social-account.sql`만 적용한다. 그 스크립트는 없는 소셜 연결 테이블을 만들고, 이메일 용도 CHECK에 `SOCIAL_SIGNUP`을 테이블마다 ALTER 한 번으로 넣는다. 제약이 없으면 추가만 한다. 이미 적용된 공유 Dev는 재실행이 필요 없고, 미적용이거나 제약이 깨진 환경용 패치다. 회원 행은 바꾸지 않는다. `docs/ReSpark.sql` 전체는 이번 작업에서 다시 쓰지 않았다.

`GET /api/v1/terms`는 시행 중인 약관 기준정보와 HTML 주소(`contentUrl`)를 조회한다. 약관 HTML 게시는 후속이다. `POST /api/v1/auth/signup`은 확인 200의 일회용 증표가 있는 요청만 회원, 비밀번호 해시, 약관 동의를 한 트랜잭션으로 저장한다. 발송 201에는 증표가 없다. 닉네임은 서버가 만들어 응답에 넣는다. 요청·응답 예시는 `docs/email-signup-api-examples.md`에 있다. `POST /api/v1/auth/login`은 가입 때 저장한 비밀번호 해시와 회원 상태를 확인한 뒤에만 HS256 JWT를 발급한다. `sub`는 회원 UUID다. 서명 비밀값, 발급자, 대상, 유효 시간은 외부 설정 `JWT_SECRET_BASE64`, `JWT_ISSUER`, `JWT_AUDIENCE`, `JWT_ACCESS_TOKEN_TTL`이다. `JWT_SECRET_BASE64`는 32바이트 이상을 표준 Base64로 인코딩한 값이고 기본 비밀값은 없다. 발급과 Spring Security 검증이 그 값을 함께 쓴다. Gateway가 토큰을 직접 검증하면 같은 환경의 비밀값과 issuer, audience가 필요하다. 이미 발급된 RS256 토큰은 거절되므로 다시 로그인한다. 응답 본문은 공통 프로필이고 토큰은 넣지 않는다. 로그인 200의 `Authorization` 응답 헤더에 `Bearer <accessToken>`을 둔다. 프론트는 그 값을 다음 요청의 `Authorization`에 그대로 보낸다. 쿠키는 쓰지 않고, Dev/Prod 키 기본값은 두지 않는다. 발급 설정이 없으면 성공 프로필을 반환하지 않는다. 본인 조회는 같은 `Authorization` 값으로 검증한다. 연동 메모는 `docs/email-login-access.md`다. `GET /api/v1/users/{userId}`는 검증된 회원 UUID와 경로 userId가 같을 때만 저장 프로필을 반환한다. `GET /api/v1/users/{userId}/public-profile`은 로그인과 요청 본문 없이 판매자의 `userId`, `nickname`, `profileImageKey`만 반환한다. 사진이 없으면 `profileImageKey`는 null이다. ACTIVE 회원만 `200`이고, 없는 회원·정지 회원·탈퇴 회원은 같은 `404`/`4200`이다. 이메일, 상점 소개, 거래 건수, 평점, 후기는 포함하지 않는다. 본인 조회와 프로필 수정·탈퇴의 인증은 그대로다. 다른 회원 리소스는 `403`/`4300`이고, 관리자 조회 거절은 `403`/`4301`이다. 403 코드 대역은 합의 전 임시 번호라 공유 명세에는 넣지 않는다. 토큰 없이 열리는 인증 경로는 `POST /api/v1/auth/signup`, `POST /api/v1/auth/login`, `POST /api/v1/auth/social/signup`, `POST /api/v1/auth/social/login`, `POST /api/v1/auth/password/reset`이다. 재설정 요청 필드는 `email`, `verificationToken`, `password`다. `password`가 새 비밀번호다. 로그인한 변경 `PATCH /api/v1/auth/password`는 Bearer, `currentPassword`, `verificationToken`, `password`가 필요하다. 재설정은 `PASSWORD_RESET` 증표가 맞고 한 번만 쓰인다. 없는 계정, 정지, 탈퇴의 공개 재설정은 같은 `401`/`4100`이다. 소셜 전용 회원(member_credential 없음)은 비밀번호 재설정·변경 대상이 아니며 같은 `401`/`4100`이다. 로그인과 로그인한 변경은 정지 `401`/`4101`, 탈퇴 `401`/`4102`를 유지한다. 다른 용도 증표와 이메일 불일치는 `400`/`4004`다. 틀린 증표는 저장하지 않는다. `DELETE /api/v1/users/{userId}`는 본인 Bearer와 `WITHDRAW` 확인 200의 `verificationToken`이 필요하다. 이메일 회원은 `currentPassword`, Google 소셜 전용(비밀번호 행 없음)은 `idToken` 재인증이 필요하다. 성공 `204`는 `WITHDRAWN`과 `withdrawnAt`만 저장하고 증표를 한 번 소비한다. 틀린 현재 비밀번호는 `401`/`4100`이고 증표는 남는다. 다른 용도 증표는 `400`/`4004`이고 저장하지 않는다. 탈퇴 전 토큰으로 본인 조회를 하면 `401`/`4102`다. 거래·결제·채팅 데이터 삭제와 보관 범위는 합의 전이라 회원 행은 지우지 않는다. Google 소셜은 `GOOGLE_CLIENT_ID`를 audience로 idToken의 서명, 발급자, 만료를 검증하고 `sub`로 연결한다. 검증된 Gmail과 email_verified가 참이고 hd가 있는 Workspace는 인증번호 없이 그 주소를 저장한다. email_verified가 참이어도 Gmail이 아니고 hd가 없는 외부 이메일은 SOCIAL_SIGNUP 증표가 필요하다. 이메일이 없거나 자체 확인이 필요하면 `SOCIAL_SIGNUP` 증표 주소를 저장한다. 닉네임은 서버가 만들고 비밀번호 행은 만들지 않는다. 가입 201에는 토큰이 없고, 토큰은 소셜 로그인 200의 `Authorization` Bearer다. `GOOGLE_CLIENT_ID`가 없어도 앱과 이메일 가입·로그인은 기동한다. 그 값이 없으면 Google 인증은 성공으로 처리하지 않는다. Client Secret과 OAuth JSON은 쓰지 않는다. 로그아웃, 갱신, 가입 후 자동 로그인은 연결하지 않았다. `MAIL_HOST`가 있으면 SMTP로 인증번호를 보내고, 없으면 발송은 실패하고 챌린지는 롤백된다. Gmail은 `smtp.gmail.com:587`과 STARTTLS를 쓰고, 발신 계정·발신 주소·앱 비밀번호는 환경마다 주입한다. 이 저장소에는 Config Server 클라이언트가 없다. 회원 원장 엔티티는 `member` 테이블에 매핑한다.

이메일 인증은 이메일과 용도마다 아래 제한을 적용한다. 수는 팀 합의 전 로컬 검증용 임시값이다.

- 같은 이메일 재발송 간격: 60초
- 같은 이메일 시간당 발송: 5회
- 잘못된 인증번호: 5회 실패 후 15분 잠금. 재발송만으로는 실패 횟수가 초기화되지 않는다.
- 인증번호 유효 시간: 10분. 명세에 없어 임시값이다. 15분 잠금이 끝나는 시점에는 그 전에 받은 번호가 만료되므로, 잠금 해제 후 새 번호를 받아 확인한 `verificationToken`으로 가입한다.
- 공개 이메일 인증은 `SIGNUP`, `SOCIAL_SIGNUP`, `PASSWORD_RESET`, `PASSWORD_CHANGE`, `WITHDRAW`를 처리한다. `SIGNUP`과 `SOCIAL_SIGNUP` 증표는 서로 쓸 수 없다. `verificationCode`는 확인 요청에만 넣는다. 확인 200은 용도별 일회용 `verificationToken`을 준다. 발송 201에는 없다.
- 가입·재설정·변경의 새 비밀번호는 10~20자이며 숫자, 영문 대문자, 영문 소문자, 특수문자(`! ~ - * ^`) 중 3종류 이상이어야 한다. 규칙에 맞지 않으면 해시하기 전에 `400`/`4013`로 거절한다. UTF-8 기준 72바이트를 넘으면 해시하기 전에 `400`/`4011`로 거절한다. 로그인과 변경의 현재 비밀번호에는 이 규칙을 적용하지 않는다.

제한에 걸리면 `429`이고 내부 코드는 `9000`(재발송 간격), `9001`(시간당 발송), `9002`(인증 시도)이다. 중복 이메일 `409`/`4009`는 409 코드 대역 합의 전 임시 번호다. 이메일 가입의 닉네임 충돌은 새 후보로 다시 저장한다. 한도 테이블은 `docs/ReSpark.sql`에 없다. 빈 회원 스키마에는 `docs/sql/member-init.sql`이 만든다. 옛 추출본만 있는 로컬 스키마는 `docs/sql/email-verification-limit.sql`로 그 테이블만 추가한다. 베이스 테이블이 하나라도 있는 스키마에는 `member-init.sql`을 적용하지 않는다. 테이블이 0개인 Prod `user`에는 한 번 적용하고, 이미 테이블이 있는 Dev `user`에는 적용하지 않는다. 로그인 코드는 develop의 PR #7 머지를 이 브랜치에 반영했다. 일반 실행은 `bootRun`이다.

## 주요 기능

- `POST /api/v1/email/verifications`
- `POST /api/v1/auth/signup`, `/login`, `/social/signup`, `/social/login`, `/logout`, `/password/reset`, `PATCH /password`
- `GET`, `PATCH`, `DELETE /api/v1/users/{userId}`
- `GET /api/v1/users/{userId}/public-profile`
- `POST`, `GET /api/v1/users/{userId}/address`
- `POST /api/v1/users/{userId}/payout-account/onboarding-link`
- `POST /api/v1/users/{userId}/payout-account/sync`
- `GET /api/v1/users/{userId}/payout-account/status`
- `POST /api/v1/users/{userId}/payout-accounts`, `GET /api/v1/users/{userId}/payout-accounts`, `GET /payout-accounts/{accountId}`, `PUT /payout-accounts/{accountId}/default`, `DELETE /payout-accounts/{accountId}`
- `GET /api/v1/terms`, `GET /api/v1/admin/{userId}`

프론트·구매 연동은 `payout-account`와 `payout-accounts`만 쓴다. `POST`/`GET /api/v1/users/{userId}/account`는 사용하지 않는다. 본문을 받아도 `member_payout_account`에 넣지 않고 Stripe를 호출하지 않으며, 본인 호출은 `410`/`4018`이다. 계좌번호는 읽지 않는다. 프론트 순서는 `ONBOARD` 링크의 `url`로 이동하고, 복귀 후 `sync`, 그다음 `GET .../payout-accounts`다. 구매·정산에 넘길 `accountId`는 `sync`가 성공할 때만 생긴다. 링크 발급과 복귀 URL만으로는 계좌 행이 없다. 완료 후 다시 `ONBOARD`하면 `409`/`4019`다. 은행을 하나 더 붙일 때는 Stripe.js가 발급한 `btok_`만 `POST .../payout-accounts`로 보낸다. 회원 서버는 원본 계좌번호를 받지 않는다. `UPDATE`는 계좌 교체용이며 두 번째 은행을 추가하지 않는다. 예금주·계좌번호를 받아 인증을 요청하는 API는 없다. 로그인한 본인만 호출한다. 브라우저 Bearer를 받고, Gateway가 `X-Internal-Token`을 붙이면 그 `sub`와 경로 `userId`가 같아야 한다. 헤더가 없으면 Bearer의 회원 UUID와 경로가 같아야 한다. `X-Service-Token`과 서비스 전용 조회 API는 없다. 구매배송은 로그인한 본인의 `GET /api/v1/users/{userId}/payout-accounts/{accountId}`로 계좌 상세를 조회한다.

`purpose`가 `ONBOARD`이고 `member_stripe_account`가 없으면 대시보드 없는 연결 계정을 만든 뒤 `account_onboarding` 링크를 준다. 매핑이 있고 Stripe 조회가 미완료면 같은 타입의 링크만 다시 준다. 이미 지급 가능한 계정에 `ONBOARD`를 내면 `409`/`4019`이며 그 purpose로는 링크를 다시 발급하지 않는다. `UPDATE`는 지급 가능한 계정에만 주고 `account_update` 창을 연다. 링크 응답은 `url`, `expiresAt`, `purpose`, `linkType`이고 `acct_`는 넣지 않는다.

복귀 화면 도착만으로는 저장하지 않는다. `POST .../payout-account/sync`가 성공할 때만 `ba_` 행을 upsert하고, 그때 구매·정산에 넘길 `accountId`가 생긴다. 은행 목록은 `Stripe-Version: 2026-11-18.preview`의 `GET /v1/accounts/{acct}/external_accounts?object=bank_account`다. `id`는 `external_account_id`, `last4`는 끝 4자리, `routing_number`가 20자 이하면 `bank_code`다. 외부 계좌 status가 `new`, `verified`, `validated`이고 수취 capability가 `active`이며 `requirements`의 현재 제출분이 없을 때만 `VERIFIED`다. `verification_failed` 또는 `errored`는 `FAILED`다. `tokenized_account_number_deactivated`와 그 외 미완료는 `PENDING`이다. `FAILED`와 `PENDING`은 기본이 될 수 없다. 기본 계좌는 `VERIFIED` 가운데 `default_for_currency`가 참인 계좌다. 없으면 첫 `VERIFIED`다. `PENDING`은 기본이 아니고, 그 지정은 `409`/`4020`이다. 목록 호출이 실패하거나 `ba_`가 없으면 행을 만들지 않고 sync는 `502`/`5020`이다. Stripe 목록에 없는 기존 `ba_`는 소프트 삭제한다. 삭제는 `DELETE /api/v1/users/{userId}/payout-accounts/{accountId}`다. 본인만 호출하고, Stripe `DELETE /v1/accounts/{acct}/external_accounts/{ba}`가 성공한 뒤에만 로컬 행을 소프트 삭제한다. Stripe가 거절하면 로컬 행은 유지하고 `502`/`5020`이다. 같은 `ba_`는 한 행이다. 상태 조회는 요약 행을 쓰지 않는다. `registrationStatus`의 `COMPLETE`는 수취 capability가 `active`이고 현재 제출분이 없을 때만이며, 응답에 `acct_`를 넣지 않는다. 매핑이 없으면 상태는 `200`/`UNREGISTERED`이고 sync는 `404`/`4201`이다. 회원 원장이 없으면 `404`/`4200`이다. Stripe 호출에 실패하거나 비밀키·복귀·갱신 주소가 없으면 `502`/`5020`이며 `VERIFIED`로 두지 않는다. 다른 회원은 `403`/`4300`이다. `4019`와 `4020`은 409 대역 합의 전이다. 소셜 `400`/`4016`, `409`/`4017`과 겹치지 않는다. `4200`, `4201`, `5020`도 대역 합의 전이고 기존 코드 값과 겹치지 않는다.

목록·단건은 DB 요약이다. 구매는 `accountId`를 고른다. 정산 전달 필드는 `stripeAccountId`와 `externalAccountId`다. 전체 계좌번호는 응답에 없다. `VERIFIED`만 `PUT .../default`로 기본이 된다. 아니면 `409`/`4020`이다.

## 기술 스택

- Java 17
- Spring Boot 4.0.10
- MySQL 8.0
- Spring Data JPA, Hibernate `ddl-auto: validate`
- springdoc-openapi 3.2.0
- Gradle 9
- 로컬 실행: IntelliJ Run 또는 Gradle `bootRun`, 기존 MySQL, MySQL Workbench

## 서비스 구성

이 저장소는 `user-service` 하나다. 현재 API 경로는 정의서의 `/api/v1/email`, `/api/v1/auth`, `/api/v1/users`, `/api/v1/terms`, `/api/v1/admin`이다. 다른 서비스의 데이터베이스에는 접근하지 않는다.

결제 승인과 Kafka 발행·소비는 이 서비스에 없다.

## 디렉터리 구조

```text
src/main/java/com/spark/user/
├── common/
│   ├── config/
│   ├── entity/
│   └── error/
├── member/
│   ├── entity/
│   └── repository/
├── email/
├── auth/
├── user/
├── address/
├── account/
├── payout/
├── terms/
└── admin/
```

각 도메인은 `controller`, `service`, `dto/request`, `dto/response`로 나눈다. 회원, 약관, 이메일 인증은 `entity`와 `repository`도 둔다.

빈 스키마에 한 번 실행하는 SQL은 `docs/sql/member-init.sql`이다. 이 파일은 배송지 다음에 `member_stripe_account`, `member_payout_account`, `member_login_session`, `member_login_session_token`도 만든다. 옛 추출본만 적용된 로컬 스키마의 보완 SQL은 `docs/sql/email-verification-limit.sql`이다. `#13`으로 이미 초기화한 스키마에 배송지만 더할 때는 `docs/sql/shipping-address.sql`을 쓴다. 설계 추출본 `docs/sql/member-schema.sql`은 실행하지 않는다. 베이스 테이블이 0개인 스키마는 이 파일 하나가 회원, 소셜, 배송지, Stripe 테이블과 약관 4건을 만든다. 이미 테이블이 있는 Dev `user`에는 `member-init.sql`과 `member-social-account.sql`을 다시 실행하지 않는다. 그 스키마에는 `docs/sql/shipping-address-region.sql`과 `docs/sql/member-stripe-account.sql`을 사람이 적용한다. 이 엔티티가 있는 앱은 `ddl-auto: validate`라서 지역 컬럼, Stripe 테이블, 로그인 세션 테이블이 없으면 기동이 실패한다. 이미 테이블이 있는 Dev `user`에는 `member-init.sql`을 다시 실행하지 않고 `docs/sql/member-login-session.sql`만 사람이 적용한다. 워크플로는 SQL을 실행하지 않는다. 공유 Dev·Prod에서 이 SQL을 자동 실행하지 않는다. cipher `payout_account`는 만들지 않는다.

## 리프레시 세션

이메일 로그인과 Google 로그인은 같은 발급으로 HS256 액세스 JWT와 리프레시 토큰을 준다. 응답 본문은 기존 회원 프로필이다. `Authorization: Bearer <accessToken>`과 `X-Refresh-Token` 헤더를 쓰고, `Cache-Control: no-store`다. 이 서비스는 쿠키를 만들지 않는다. 리프레시 토큰 원문은 저장하지 않고 세션별 SHA-256만 저장한다. 절대 만료는 로그인 시점부터 14일이며 갱신해도 늘지 않는다. `JWT_ACCESS_TOKEN_TTL`과 배포 Secret은 바꾸지 않았다. `POST /api/v1/auth/refresh`는 만료된 액세스 JWT로도 호출한다. `POST /api/v1/auth/logout`은 그 리프레시 토큰의 세션만 폐기한다. 계약은 `docs/refresh-session.md`다.

## Stripe 온보딩 로컬 확인

격리 DB를 쓰는 확인은 `127.0.0.1:13348`의 `member_stripe`만 대상으로 한다. 접속 값과 비밀키는 Git에 없는 `.env.stripe.local`에만 둔다. `STRIPE_SECRET_KEY`는 비워 두고, Sandbox를 부를 때만 그 칸에 `sk_test_` 값을 붙인다. 공유 Dev SQL은 실행하지 않는다.

1. 대상 DB에 `docs/sql/member-stripe-account.sql`이 적용돼 있는지 본다. `member-init.sql`은 다시 실행하지 않는다.
2. `JWT_SECRET_BASE64`가 있는 상태로 `.\gradlew.bat bootRun`을 실행한다. `local` 프로필이 `.env.stripe.local`을 읽는다.
3. 테스트 회원으로 `POST /api/v1/auth/login`하고 응답 헤더 `Authorization`을 저장한다.
4. 본인 `userId`로 아래 `ONBOARD`를 호출하고, 응답 `url`로 브라우저를 연다. URL 전체를 로그나 채팅에 남기지 않는다.
5. Stripe가 복귀 주소로 돌아오면 `status`만 믿지 말고 `sync`를 호출한다. 화면 도착만으로 계좌 행이나 `accountId`가 생기면 안 된다. 구매·정산에 넘길 `accountId`는 `sync` 성공 후에만 있다.
6. 링크가 만료되면 같은 `purpose`로 4번을 다시 호출한다. 이미 지급 가능한 계정의 링크 재발급은 `UPDATE`다. 은행을 하나 더 붙일 때는 `btok_`를 `POST .../payout-accounts`로 보낸다.

`scripts/link-stripe-account.ps1`은 격리 DB에 이미 있는 `acct_`를 수동으로 매핑할 때만 쓴다. 매핑이 없으면 `ONBOARD`가 계정을 만든다. 공유 Dev에 배포하려면 대상 DB에 `docs/sql/shipping-address-region.sql`과 `docs/sql/member-stripe-account.sql`을 사람이 적용한다. Dev에서 `member-init.sql`을 다시 실행하지 않는다. 테이블이 없으면 `validate`로 기동이 실패한다. `member-social-account.sql`도 다시 실행하지 않는다. `Deploy-Dev`와 `Deploy-Prod`는 저장소 Secret `STRIPE_SECRET_KEY`를 컨테이너 환경변수 `STRIPE_SECRET_KEY`로 넘긴다. 별도 Prod 키 이름은 없다. SQL은 실행하지 않는다. 계정 ID와 비밀키는 저장소에 적지 않는다. 연결 계정은 `dashboard`가 `none`이다. 플랫폼이 요구 정보를 받는다. 첫 신원 인증은 `ONBOARD`다. 완료 계정의 은행 추가는 `POST .../payout-accounts`의 `btok_`다. `UPDATE`의 `account_update`는 기존 은행을 바꾼다. 복귀 후 `sync`가 `ba_`를 저장한다. 이미 만든 Express 계정은 대시보드 종류를 바꿀 수 없다. 플랫폼 Stripe 계정 국가와 판매자 연결 계정 국가는 다르다. 한국은 플랫폼 가입 국가가 아니다. 로컬 Sandbox에서 같은 테스트 회원의 은행 두 개가 Stripe 목록에 같이 남고, sync 뒤 회원 DB와 `GET payout-accounts`에서 `VERIFIED` 두 행으로 조회됐다. 다시 sync해도 행이 늘거나 줄지 않았다. 공유 Dev DB는 실행하지 않았다. 연동 계약은 위 순서와 `410`/`4018`로 문서에 확정한다.

### 구매·프론트 요청과 응답

연동은 `payout-account`와 `payout-accounts`만 쓴다. 순서는 `ONBOARD` 링크, `url` 이동, 복귀 후 `sync`, `GET payout-accounts`다. 은행을 하나 더 붙일 때는 플랫폼 publishable key로 `stripe.createToken("bank_account", ...)`를 호출하고, 응답 `btok_`만 `POST /api/v1/users/{userId}/payout-accounts`에 넣는다. 토큰의 국가와 통화는 연결 계정과 같아야 한다. 구매·정산에 넘길 `accountId`는 `sync` 성공 후에만 있다. 구매는 `verificationStatus`가 `VERIFIED`인 행만 고른다. `POST`/`GET /account`는 호출하지 않는다. 인증은 로그인 Bearer다. Gateway를 통하면 `X-Internal-Token`의 `sub`가 경로 `userId`와 같아야 한다. 원본 계좌번호는 요청에 넣지 않는다.

`ONBOARD` 요청:

```json
POST /api/v1/users/{userId}/payout-account/onboarding-link
{"purpose":"ONBOARD"}
```

`201` 응답에서 `url`로 이동한다.

```json
{
  "url": "https://connect.stripe.com/setup/s/example",
  "expiresAt": "2030-01-01T00:05:00Z",
  "purpose": "ONBOARD",
  "linkType": "account_onboarding"
}
```

완료된 계정의 계좌 교체는 `{"purpose":"UPDATE"}`이고 `linkType`은 `account_update`이다. 그 창은 기존 은행을 바꾼다. 두 번째 은행은 아래처럼 `btok_`만 보낸다. 완료 계정에 `ONBOARD`를 내면 `409`/`4019`이다.

```json
POST /api/v1/users/{userId}/payout-accounts
{"bankAccountToken":"btok_..."}
```

`201`은 추가된 요약 한 건이다. `btok_`가 아니면 `400`/`4000`이다. 매핑이 없으면 `404`/`4201`이다. 수취가 끝나지 않았으면 `409`/`4019`이다. Stripe가 거절하면 `502`/`5020`이고 행을 만들지 않는다.

복귀 후 `POST /api/v1/users/{userId}/payout-account/sync`가 성공해야 아래 `accountId`가 생긴다. 구매는 그 `accountId`를 고르고, 지급 전달에 `stripeAccountId`와 `externalAccountId`를 쓴다. 링크 응답과 복귀 URL만으로는 이 행이 없다.

```json
[
  {
    "accountId": "33333333-3333-4333-8333-333333333333",
    "userId": "11111111-1111-4111-8111-111111111111",
    "stripeAccountId": "acct_example",
    "externalAccountId": "ba_example",
    "holderName": "홍길동",
    "bankName": "예시은행",
    "bankCode": "004",
    "last4": "6789",
    "verificationStatus": "VERIFIED",
    "defaultAccount": true
  }
]
```

`GET /api/v1/users/{userId}/payout-account/status`는 요약이 아니다. 매핑이 없으면 `{"userId":"...","registrationStatus":"UNREGISTERED"}`다. 지급 가능하면 `registrationStatus`만 `COMPLETE`다.

목록은 `GET /api/v1/users/{userId}/payout-accounts`, 단건은 `GET .../payout-accounts/{accountId}`다. 구매배송도 이 본인 단건을 조회한다. 서비스 전용 API는 없다. 기본 지정은 `PUT .../payout-accounts/{accountId}/default`이고 본문이 없다. `VERIFIED`만 기본이 된다. `FAILED`와 `PENDING`은 `409`/`4020`이다. 삭제는 `DELETE .../payout-accounts/{accountId}`다. 성공은 `204`이고, Stripe 삭제가 성공한 뒤에만 소프트 삭제한다. Stripe가 거절하면 `502`/`5020`이고 행은 남는다.

## Stripe 설정 이름

`local`, `dev`, `prod`가 같은 환경변수 이름을 읽는다. `local`의 복귀·갱신 주소 기본값은 비어 있다. `dev`와 `prod`는 아래 주소로 동작하고, 같은 이름의 환경변수가 있으면 덮어쓴다. URL Secret은 필수가 아니다. 비밀키가 없어도 회원 서비스는 기동하고, 온보딩 호출만 `502`/`5020`이다. `application-dev.yml`에는 localhost 주소를 적지 않는다. `.env.stripe.local`은 `local`이 추가로 가져오고 Git에는 올리지 않는다.

| 프로필 | 복귀 기본값 | 갱신 기본값 |
|---|---|---|
| `dev` | `https://dev-frontend-user-lemon.vercel.app/mypage/accounts` | 복귀 주소 뒤에 `?stripe=refresh` |
| `prod` | `https://www.respark.shop/mypage/accounts` | 복귀 주소 뒤에 `?stripe=refresh` |

| 프로퍼티 | 환경변수 | 비었을 때 |
|---|---|---|
| `stripe.connect.secret-key` | `STRIPE_SECRET_KEY` | 온보딩 호출이 `502`/`5020` |
| `stripe.connect.return-url` | `STRIPE_CONNECT_RETURN_URL` | `local`은 온보딩 호출이 `502`/`5020`. `dev`·`prod`는 위 기본 URL |
| `stripe.connect.refresh-url` | `STRIPE_CONNECT_REFRESH_URL` | `local`은 온보딩 호출이 `502`/`5020`. `dev`·`prod`는 위 기본 URL |
| `stripe.connect.api-base-url` | `STRIPE_API_BASE_URL` | `https://api.stripe.com` |
| `stripe.connect.api-version` | `STRIPE_API_VERSION` | `2026-11-18.preview` |
| `stripe.connect.country` | `STRIPE_CONNECT_COUNTRY` | `us` |
| `stripe.connect.currency` | `STRIPE_CONNECT_CURRENCY` | `usd` |

`Deploy-Dev`와 `Deploy-Prod`는 저장소 Secret `STRIPE_SECRET_KEY` 하나를 컨테이너 환경변수 `STRIPE_SECRET_KEY`로 넘긴다. 별도 Prod 키 이름은 없다. Dev는 비어 있는 Stripe 값을 컨테이너에 넣지 않아 위 기본값을 지우지 않는다. 필수 시크릿 목록에는 넣지 않아, 비밀키가 없어도 로그인 배포는 중단되지 않는다. Prod는 SSH 액션 `env`, `with.envs`, 원격 `docker run -e STRIPE_SECRET_KEY`로 같은 값을 넘긴다. `application-prod.yml`의 `stripe.connect.secret-key`가 그 환경변수를 읽는다. 복귀·갱신 URL Secret은 Prod 잡에 넣지 않는다. 연결 계정 국가와 통화의 기본값은 `us`, `usd`이고 `STRIPE_CONNECT_COUNTRY`, `STRIPE_CONNECT_CURRENCY`로만 덮인다. 플랫폼 Stripe 계정 국가와 판매자 연결 계정 국가는 다르다. 한국은 플랫폼 가입 국가가 아니다. 배송지 country는 연결 계정 국가로 복사하지 않는다. 비밀키 값은 저장소, 워크플로, 로그에 적지 않는다. 상태 조회의 매핑 없음은 Stripe를 호출하지 않는다. 계정 생성, 링크, sync, 매핑이 있는 상태 조회는 설정이 없으면 `502`/`5020`이다. 이미 테이블이 있는 Dev에는 배포 전에 `docs/sql/shipping-address-region.sql`과 `docs/sql/member-stripe-account.sql`을 사람이 적용한다. `member-init.sql`은 다시 실행하지 않는다. 테이블이 0개인 Prod `user`는 `member-init.sql` 한 번으로 Stripe 테이블도 만든다. 테이블이 없으면 `validate`에서 기동이 실패한다. 워크플로는 SQL을 실행하지 않는다.

## HS256 로컬 테스트

1. **기존 회원 DB로 준비한다.** 저장소 루트의 `.env`를 열고 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`가 기존 로컬 회원 DB를 가리키는지 확인한다. `.env`가 없으면 `.env.example`을 복사한다. 이미 초기화된 DB는 SQL을 다시 실행하지 않는다. 처음이면 [로컬 DB 준비](#로컬-db-준비)를 먼저 따른다.
2. **HS256 비밀값을 한 번 설정한다.** [macOS·Windows 키 생성 방법](#로컬-jwt-비밀값)을 따라 `JWT_SECRET_BASE64` 한 줄을 `.env`에 넣는다. `JWT_ISSUER`, `JWT_AUDIENCE`, `JWT_ACCESS_TOKEN_TTL`은 기존 값 또는 `.env.example`의 로컬 예시를 쓴다. 기존 RSA 키 두 줄만으로는 로그인할 수 없다. 가입된 테스트 계정이 있으면 SMTP는 필요 없다. 계정이 없으면 [이메일 가입 절차](#4-회원-앱만-켜서-테스트)를 따른다.
3. **저장소 루트에서 앱을 실행한다.** IntelliJ는 JDK 17, `local` 프로필, 저장소 루트를 작업 디렉터리로 설정해 Run 한다. 터미널에서 실행할 때는 아래 명령을 사용한다.

   | 환경 | 실행 명령 |
   |---|---|
   | macOS 터미널 | `bash ./gradlew bootRun` |
   | Windows PowerShell | `.\gradlew.bat bootRun` |

4. **Swagger를 열고 로그인한다.** 콘솔의 `Tomcat started on port` 뒤 숫자로 `http://127.0.0.1:<포트>/swagger-ui.html`을 연다. `POST /api/v1/auth/login`이 `200`이면 본문에서 `userId`를 복사하고, 응답 헤더 `Authorization`에서 `Bearer `를 뺀 토큰을 Swagger **Authorize**에 넣는다. 이전 RS256 토큰이 저장돼 있다면 지우고 이번 로그인 토큰을 넣는다.
5. **같은 회원으로 보호 API를 확인한다.** `GET /api/v1/users/{userId}`와 `GET /api/v1/users/{userId}/address`가 모두 `200`인지 본다. 배송지를 등록하지 않은 계정의 목록은 `[]`다. Authorize를 지우고 다시 호출하면 `401`이다. Authorize를 비운 `GET /api/v1/users/{userId}/public-profile`은 ACTIVE 회원이면 `200`이고 본문은 `userId`, `nickname`, `profileImageKey`뿐이다.

## 실행 방법

**기존 MySQL 확인 → [로컬 DB 준비](#로컬-db-준비) → [macOS 터미널](#macos-터미널) · [Windows PowerShell](#windows-powershell) 중 하나로 실행 → [Swagger 확인](#swagger-확인)**

MySQL은 평소 쓰던 Workbench 접속을 연다. 접속 정보에서 **호스트·포트·DB 이름**을 확인한다. 예전 시작 스크립트와 IntelliJ에서 서로 다른 MySQL을 썼다면, 이번에 사용할 테스트 계정이 있는 쪽을 선택한다.

### 로컬 DB 준비

| 내 로컬 DB 상태 | 실행할 파일 |
|---|---|
| 처음 테스트해서 회원 DB가 없음 | Workbench에서 빈 회원 DB를 만든 뒤 `docs/sql/member-init.sql` 전체를 한 번 실행한다. |
| 회원 DB는 있으나 테이블이 하나도 없음 | 해당 DB를 선택하고 `docs/sql/member-init.sql` 전체를 한 번 실행한다. |
| 예전 `member-schema.sql`만 적용해 `email_verification_limit`이 없음 | `docs/sql/email-verification-limit.sql`을 실행한다. |
| 회원 DB는 준비됐고 `shipping_address`만 없음 | `docs/sql/shipping-address.sql`을 실행한다. |
| `shipping_address`는 있으나 `city`, `admin_area`, `country`가 없음 | 사람이 `docs/sql/shipping-address-region.sql`을 실행한다. 배송지 행이 있으면 그 파일은 멈춘다. `member-init.sql`은 다시 실행하지 않는다. |
| `city`, `admin_area`, `country`까지 있는 `shipping_address` | 기존 DB를 사용한다. |

Workbench 왼쪽 **Schemas**에서 사용할 DB 이름을 더블 클릭해 기본 스키마로 선택한다. SQL이 필요한 경우 **File → Open SQL Script**에서 위 파일을 연 뒤 전체를 실행한다. 테이블이 있는 DB에는 `member-init.sql`을 다시 실행하지 않는다. 아래 상세 절차는 로컬 DB에만 적용한다.

### OS별 실행

#### macOS 터미널

1. Finder에서 압축을 푼 폴더나 체크아웃한 저장소를 확인한다. 터미널에서 `README.md`, `gradlew`, `.env.example`이 함께 있는 폴더로 이동한다.
2. `java -version`으로 JDK 17을 확인한다. `.env`가 아직 없으면 아래 명령으로 만들고, 이미 있으면 편집기로 열어 기존 값을 확인한다.

   ```bash
   cp .env.example .env
   ```

3. [환경변수 입력](#환경변수-입력)에 따라 `.env`를 채운 후 같은 폴더에서 실행한다.

   ```bash
   bash ./gradlew bootRun
   ```

#### Windows PowerShell

1. 파일 탐색기에서 압축을 푼 폴더나 체크아웃한 저장소를 확인한다. PowerShell에서 `README.md`, `gradlew.bat`, `.env.example`이 함께 있는 폴더로 이동한다.
2. `java -version`으로 JDK 17을 확인한다. `.env`가 아직 없으면 아래 명령으로 만들고, 이미 있으면 편집기로 열어 기존 값을 확인한다.

   ```powershell
   Copy-Item .env.example .env
   ```

3. [환경변수 입력](#환경변수-입력)에 따라 `.env`를 채운 후 같은 폴더에서 실행한다.

   ```powershell
   .\gradlew.bat bootRun
   ```

IntelliJ로 실행할 경우 `com.spark.user.UserServiceApplication`, JDK 17, 작업 디렉터리 저장소 루트를 사용한다. 프로필은 `local`이다. IntelliJ Run 구성에 넣은 환경변수는 터미널 실행으로 전달되지 않으므로 두 실행 방식에서 같은 값을 쓰려면 루트 `.env`를 사용한다.

### Swagger 확인

터미널이나 IntelliJ Run 콘솔에서 `Tomcat started on port` 뒤 숫자를 찾는다. 예를 들어 `54321`이면 `http://127.0.0.1:54321/swagger-ui.html`을 연다. `GET /api/v1/terms` 실행 결과가 `200`이고 SERVICE, PRIVACY, PAYMENT, MARKETING이 있으면 DB 연결을 확인한 것이다.

로그인 확인은 같은 주소에서 이어간다. `POST /api/v1/auth/login`이 `200`이면 응답 헤더 `Authorization`의 Bearer를 저장한다. Swagger Authorize에는 `Bearer`를 뺀 토큰만 넣는다. 본문 `userId`로 `GET /api/v1/users/{userId}`와 `GET /api/v1/users/{userId}/address`를 확인한다. 토큰이 없으면 `401`이고, 다른 회원 UUID는 `403`이다. 같은 `userId`의 `GET /api/v1/users/{userId}/public-profile`은 Authorize 없이 `200`이다. 입력 예시는 [회원 앱만 켜서 테스트](#4-회원-앱만-켜서-테스트)와 [PR #11 배송지 수동 테스트](#팀원-수동-테스트-pr-11-배송지)에 있다.

### DB 준비 상세

### 1. 빈 회원 스키마

Workbench에서 평소 접속을 연다. 새 접속은 만들지 않는다. 로컬에서 처음 한 번은 빈 데이터베이스만 만든다. 앱은 이 데이터베이스를 만들지 않는다. 테이블이 있는 스키마에는 아래 `CREATE DATABASE`와 초기 SQL을 실행하지 않는다.

```sql
CREATE DATABASE member
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_0900_ai_ci;
```

이미 쓰는 빈 스키마 이름이 있으면 그 이름을 쓰고, `DB_URL`의 데이터베이스 이름과 같게 한다. 로컬 예시 이름은 `member`다. Dev·Prod 데이터베이스 이름은 `user`다. 이미 테이블이 있는 Dev `user`에는 이 단계와 `member-init.sql`을 적용하지 않는다. 테이블이 0개인 Prod `user`에는 `member-init.sql`을 한 번 적용한다.

`USE member`, `CREATE DATABASE`, `member_query`가 들어 있는 `docs/sql/member-schema.sql`은 설계 추출본이라 실행하지 않는다. `member_query.profile_card`는 현재 회원 앱이 읽지 않는다. 나중에 그 스키마가 필요하면 DBA가 `member_query`를 따로 만들고, 앱 DB 사용자에게 그 스키마 권한을 준다.

### 2. 초기 SQL

빈 스키마와 이미 테이블이 있는 스키마는 다른 파일을 쓴다. 판단 기준은 스키마 이름이 아니라 베이스 테이블 수다. 0개면 `member-init.sql` 한 번이고, 1개 이상이면 그 파일을 실행하지 않는다.

#### 빈 스키마

Workbench에서 1번의 빈 스키마를 선택한 뒤 `docs/sql/member-init.sql` 전체를 실행한다. 파일에는 `USE`가 없다. 선택한 스키마에 회원, 자격 증명, 소셜 연결, 약관, 약관 동의, 이메일 인증, 인증 제한, 배송지, `member_stripe_account`, `member_payout_account`와 약관 4건을 만든다. 더미 회원, 더미 배송지, Stripe 연결 ID는 넣지 않는다. 스키마를 선택하지 않았거나 베이스 테이블이 하나라도 있으면 실행은 중단된다. 같은 파일은 다시 실행하지 않는다.

mysql 클라이언트를 쓸 때는 데이터베이스 인자로 그 스키마를 지정한다.

```bash
mysql -u DB_USERNAME -p --default-character-set=utf8mb4 member < docs/sql/member-init.sql
```

Windows PowerShell에서는 저장소 루트에서 `source`로 실행한다. `-p`는 SQL을 넣기 전에 비밀번호를 묻는다. `mysql`이 경로에 없으면 기존 MySQL 설치의 `mysql.exe`를 쓴다.

```powershell
mysql -u DB_USERNAME -p --default-character-set=utf8mb4 member --execute "source docs/sql/member-init.sql"
```

`DB_USERNAME`과 `member`는 실제 계정과 빈 스키마 이름으로 바꾼다. PowerShell에서 `<`는 리다이렉션이라 스키마 이름 앞에 붙이지 않는다.

초기화 계정은 그 빈 스키마에 `CREATE`, `CREATE ROUTINE`, `INSERT`가 필요하다. `CREATE`는 테이블, `CREATE ROUTINE`은 `apply_member_init` 프로시저, `INSERT`는 약관 4건이다. 이 파일은 프로시저를 만들기 전에 `DROP PROCEDURE`를 실행하지 않는다. 프로시저가 없는 빈 스키마에서는 `ALTER ROUTINE`을 미리 검사하지 않는다. MySQL 기본값은 `automatic_sp_privileges`가 켜진 상태다. 이때 프로시저를 만든 계정에 그 루틴의 `EXECUTE`와 `ALTER ROUTINE`이 자동으로 붙어, 같은 계정이 `CALL`과 마지막 `DROP PROCEDURE`를 실행한다. 이 값이 꺼져 있으면 자동으로 붙지 않으므로, 그 계정에 `EXECUTE`와 `ALTER ROUTINE`이 따로 있어야 `CALL`과 `DROP PROCEDURE`가 된다.

#### 기존 로컬 스키마

`docs/sql/member-schema.sql`만 적용해 `email_verification_limit`이 없는 로컬 스키마는, 그 스키마를 선택한 뒤 `docs/sql/email-verification-limit.sql`을 실행한다. 파일에는 `USE`가 없다. `CREATE TABLE IF NOT EXISTS`로 그 테이블만 추가한다. 회원 행과 약관 행은 넣거나 고치지 않는다. `member-init.sql`은 실행하지 않는다. 같은 이름의 테이블이 있으면 이 파일은 그 테이블을 바꾸지 않는다. 이 파일은 프로시저를 만들지 않으므로 `CREATE`만 있으면 된다.

```bash
mysql -u DB_USERNAME -p --default-character-set=utf8mb4 member < docs/sql/email-verification-limit.sql
```

```powershell
mysql -u DB_USERNAME -p --default-character-set=utf8mb4 member --execute "source docs/sql/email-verification-limit.sql"
```

`member`는 이미 데이터가 있는 로컬 스키마 이름으로 바꾼다. 공유 Dev·Prod `user`에는 실행하지 않는다.

#### 이미 초기화한 로컬 스키마에 배송지 추가

`docs/sql/member-init.sql`을 이미 적용한 로컬 스키마에는 그 파일을 다시 실행하지 않는다. 배송지 테이블이 없으면 그 스키마를 선택한 뒤 `docs/sql/shipping-address.sql`을 실행한다. 파일에는 `USE`가 없다. `CREATE TABLE IF NOT EXISTS`로 `shipping_address`만 추가한다. 회원 행과 약관 행은 넣거나 고치지 않는다. 같은 이름의 테이블이 있으면 이 파일은 그 테이블을 바꾸지 않는다. 프로시저를 만들지 않으므로 `CREATE`만 있으면 된다. 공유 Dev·Prod `user`에는 실행하지 않는다.

```bash
mysql -u DB_USERNAME -p --default-character-set=utf8mb4 member < docs/sql/shipping-address.sql
```

```powershell
mysql -u DB_USERNAME -p --default-character-set=utf8mb4 member --execute "source docs/sql/shipping-address.sql"
```

`member`는 `#13`으로 초기화한 로컬 스키마 이름으로 바꾼다.

#### 이미 있는 배송지 테이블의 지역 컬럼

`shipping_address`가 있고 `city`, `admin_area`, `country`가 없으면 사람이 `docs/sql/shipping-address-region.sql`을 실행한다. 파일에는 `USE`와 `CREATE DATABASE`가 없다. `address_detail`은 NULL을 허용하게 바꾸고, 그 세 컬럼이 없을 때만 추가한다. 배송지 행이 있으면 도시나 국가를 채우지 않고, 행을 지우지 않고, NOT NULL 추가 전에 신호만 내고 끝낸다. 그 경우 기존 행의 `city`, `admin_area`, `country`를 사람이 정한 뒤에만 다시 실행할 수 있다. `member-init.sql`은 다시 실행하지 않는다. 워크플로는 이 파일을 실행하지 않는다. 회원, 소셜, 정산 테이블은 바꾸지 않는다. 이미 테이블이 있는 Dev `user`에는 이 파일과 `docs/sql/member-stripe-account.sql`을 사람이 적용한다. `member-init.sql`과 `member-social-account.sql`은 다시 실행하지 않는다. 배송지 더미 행은 이 지역 SQL이 끝난 뒤 별도 스크립트로 넣는다.

앱 계정은 대상 스키마에 `SELECT`, `INSERT`, `UPDATE`, `DELETE`가 필요하다. Hibernate는 `ddl-auto: validate`만 하므로 앱 기동은 테이블을 만들거나 고치지 않는다.

### 환경변수 입력

저장소 루트의 `.env`를 편집기로 연다. `local` 프로필이 이 파일을 읽는다. 셸이나 IDE에 같은 환경변수를 따로 설정했다면 그 값이 우선한다.

기본 확인은 복사한 `.env`의 DB 접속값만 맞춘다. `MAIL_HOST`와 `JWT_SECRET_BASE64`는 비운다. `local`은 `dev`를 함께 읽지 않는다. `EUREKA_CLIENT_ENABLED`는 `false`로 둔다.

```text
DB_URL=jdbc:mysql://localhost:3306/member?serverTimezone=Asia/Seoul&characterEncoding=UTF-8
DB_USERNAME=root
DB_PASSWORD=<로컬 DB 비밀번호>
EUREKA_CLIENT_ENABLED=false
```

`DB_URL`의 호스트, 포트, 데이터베이스 이름은 이미 초기 SQL을 적용한 스키마와 같다. 그 스키마에 SQL을 다시 실행하지 않는다. 비밀번호 기본값은 없다. 실메일 가입이나 로그인을 이 기본 확인에 넣지 않는다.

약관 조회만 하면 위 DB 설정으로 [OS별 실행](#os별-실행)과 [Swagger 확인](#swagger-확인)을 진행한다. 신규 가입과 로그인까지 테스트하려면 아래 SMTP·JWT 값을 먼저 함께 설정하고 실행한다.

실메일 가입만 같은 `.env`에 SMTP를 추가하고 앱을 다시 실행한다.

```text
MAIL_HOST=smtp.gmail.com
MAIL_PORT=587
MAIL_USERNAME=<발신 Gmail 주소>
MAIL_PASSWORD=<Gmail 앱 비밀번호>
MAIL_FROM=<발신 Gmail 주소>
MAIL_SMTP_STARTTLS=true
```

로그인, 본인 조회, 배송지 확인만 `JWT_SECRET_BASE64`와 발급 설정을 추가하고 앱을 다시 실행한다. 만료 시간은 `JWT_ACCESS_TOKEN_TTL`이다. 로컬 예시는 `PT1H`이고, 예제 만료 3600000ms와 같다. 서명은 HS256이다. `JWT_ISSUER`는 `http://user-service.local`처럼 고정하고 기동 포트로 바꾸지 않는다. 값은 표준 Base64 한 줄이고 32바이트 미만이거나 형식이 아니면 앱이 기동하지 않는다. 기본 비밀값은 없다.

```text
JWT_SECRET_BASE64=
JWT_ISSUER=http://user-service.local
JWT_AUDIENCE=respark
JWT_ACCESS_TOKEN_TTL=PT1H
```

#### 로컬 JWT 비밀값

로그인과 본인 조회를 처음 테스트할 때 한 번만 만든다. 만든 값은 저장소 루트 `.env`의 `JWT_SECRET_BASE64`에 넣고 이후 실행에서 재사용한다. 다른 줄은 바꾸지 않는다. `JWT_PRIVATE_KEY`, `JWT_PUBLIC_KEY`가 남아 있어도 덮어쓰지 않는다. 앱은 그 두 값을 읽지 않는다. 약관 조회만 할 때는 이 단계를 건너뛴다. 명령은 비밀값을 화면에 출력하지 않고 임시 파일 경로만 보여 준다.

macOS 터미널:

```bash
(
  set -e
  umask 077
  jwt_dir="$(mktemp -d)"
  printf 'JWT_SECRET_BASE64=%s\n' "$(openssl rand -base64 32 | tr -d '\n')" > "$jwt_dir/jwt.env"
  printf 'JWT 설정 파일: %s\n' "$jwt_dir/jwt.env"
)
```

Windows PowerShell:

```powershell
$jwtDir = Join-Path $env:TEMP ("jwt-" + [guid]::NewGuid().ToString("n"))
New-Item -ItemType Directory -Path $jwtDir | Out-Null
$bytes = New-Object byte[] 32
[System.Security.Cryptography.RandomNumberGenerator]::Create().GetBytes($bytes)
Set-Content -Path (Join-Path $jwtDir "jwt.env") -Value ("JWT_SECRET_BASE64=" + [Convert]::ToBase64String($bytes)) -Encoding ascii
Write-Output ("JWT 설정 파일: " + (Join-Path $jwtDir "jwt.env"))
```

출력된 `jwt.env`의 `JWT_SECRET_BASE64` 한 줄을 저장소 루트 `.env`의 같은 이름 줄과 바꾼다. `JWT_ISSUER`, `JWT_AUDIENCE`, `JWT_ACCESS_TOKEN_TTL`은 `.env.example`의 로컬 예시값을 사용할 수 있다. 복사한 뒤 임시 `jwt.env`를 삭제한다. `.env`와 비밀값은 로컬에만 보관한다. 이후에는 같은 `.env`로 `bootRun`을 실행하면 된다.

### 4. 회원 앱만 켜서 테스트

설정과 기본 확인은 [환경변수 입력](#환경변수-입력)을 따른다. Eureka는 끈 상태다. 가입 응답에는 토큰이 없다. 키, 앱 비밀번호, 인증번호, 토큰 원문은 로그와 이 문서에 남기지 않는다.

1. 신규 가입은 [Swagger 가입 가이드](docs/email-signup-api-examples.md)의 발송 → 확인 → 최종 가입이다. 세 요청의 `email`은 메일을 받을 같은 주소다. 발송 `201`, 확인 `200`의 `verificationToken`, `POST /api/v1/auth/signup` `201`.
2. 가입 요청과 별도로 `POST /api/v1/auth/login`을 호출한다. 기대는 `200`이다. 응답 헤더 `Authorization`은 `Bearer`로 시작하고, 본문에는 토큰이 없다.
3. Swagger Authorize에는 `Bearer`를 뺀 토큰 문자열만 넣는다. 로그인 본문의 `userId`로 `GET /api/v1/users/{userId}`를 호출한다. 기대는 `200`이다. `swagger-ui.persist-authorization`은 브라우저를 새로 열어도 그 입력이 남는 설정이다. 브라우저에서 토큰이 유지되는지는 이 문서의 확인 항목이 아니다.

### 팀원 수동 테스트 (PR #11 배송지)

[실행 방법](#실행-방법)에 따라 DB를 준비하고, [macOS 터미널](#macos-터미널) · [Windows PowerShell](#windows-powershell) 중 하나로 앱을 실행한다. `.env`에는 DB 접속값과 로그인용 JWT 설정이 있어야 한다.

테스트 계정이 없다면 [이메일 발송 → 인증 확인 → 가입](#4-회원-앱만-켜서-테스트)을 먼저 진행한다. 이때 `.env`에 SMTP 설정도 필요하다. 기존 계정이 있다면 같은 DB에 가입된 테스트 계정으로 로그인한다.

이미 가입된 테스트 계정으로 `POST /api/v1/auth/login`을 호출한다. 기대는 `200`이다. Authorize에는 `Bearer`를 뺀 토큰 문자열만 넣는다. 경로는 Swagger 태그 **배송지**와 `docs/api-specification-fixed.csv`가 같다.

1. `POST /api/v1/users/{userId}/address`. Path `userId`는 로그인 본문 UUID다. 기대는 `201`이다.

```json
{
  "recipientName": "Alex Kim",
  "phoneNumber": "+1 512 555 0100",
  "addressLine": "123 Main St",
  "addressDetail": "Apt 4",
  "city": "Austin",
  "adminArea": "TX",
  "postcode": "78701",
  "country": "US",
  "defaultAddress": true
}
```

`addressDetail`을 빼거나 공백으로 보내면 `null`로 저장한다. `country`는 영문 2자이고 저장 전 대문자다. `US`만 허용하지 않아 `KR`도 받는다. `adminArea`는 두 글자 코드만 허용하지 않는다. `postcode`는 `78701`, `78701-1234`, 한국 우편번호를 받고 국가별 정규식은 없다. 전화번호 형식은 검사하지 않는다.

2. `GET /api/v1/users/{userId}/address`. 기대는 `200` 배열이다. 방금 등록한 `addressId`를 복사한다. `defaultAddress`는 `true`다. `country`는 `US`다.
3. `PATCH /api/v1/users/{userId}/address/{addressId}`. 기대는 `200`이고 보내지 않은 필드는 유지된다. `addressDetail`에 빈 문자열을 보내면 `null`이다.

```json
{
  "addressDetail": ""
}
```

4. 목록 `GET`을 다시 호출한다. 기대는 `200`이고 그 `addressId`의 `addressDetail`은 `null`이다. `city`는 `Austin`으로 남는다.
5. 기본이 아닌 주소를 한 건 더 등록한다. 기대는 `201`이다.

```json
{
  "recipientName": "김배송",
  "phoneNumber": "010-0000-0001",
  "addressLine": "서울시 중구 세종대로 110",
  "city": "서울",
  "adminArea": "서울특별시",
  "postcode": "04524",
  "country": "KR",
  "defaultAddress": false
}
```

6. 5번의 `addressId`로 `DELETE /api/v1/users/{userId}/address/{addressId}`. 기대는 `204`이고 본문은 없다.
7. 목록 `GET`. 기대는 `200`이고 5번 `addressId`는 없다. 1번의 기본 배송지는 남는다. 지운 행은 `deleted_at`이 채워져 있다.

거절의 기대:

| 요청 | 기대 |
|---|---|
| 토큰 없이 등록·목록·수정·삭제 | `401`. 현재 응답 code는 `4103` |
| 유효한 토큰으로 다른 회원의 `userId` | `403`. 현재 응답 code는 `4300` |
| 본인 `userId`에 다른 회원의 `addressId` | `403`. 현재 응답 code는 `4300`. 그 주소의 값과 기본 여부는 유지 |
| 기본 배송지 `DELETE` | `400`, code `4014`. `deleted_at`은 비어 있고 목록에 남는다 |
| `city`, `adminArea`, `country`, `postcode` 공백으로 수정 | `400`, code `4000`. 기존 값은 유지 |
| 토큰과 경로 `userId`는 같은데 회원 행이 없음 | 제안 `404`, code `4200`. 합의 전이며 공유 CSV에는 없다 |

등록·수정·삭제는 본인 확인 뒤 첫 DB 조회에서 그 회원 행을 `FOR UPDATE`로 잠근다. 잠금을 얻은 다음에 배송지와 기본 배송지를 조회한다. 목록 조회는 잠그지 않는다.

성공 경로·본문 필드·상태는 CSV와 같다. 등록 `201`, 목록 `200`, 수정 `200`, 삭제 `204`. 요청 필드는 `recipientName`, `phoneNumber`, `addressLine`, `addressDetail`, `city`, `adminArea`, `postcode`, `country`, `defaultAddress`다. `addressDetail`은 선택이다. 응답에는 `addressId`, `userId`가 더 있다.

아래는 현재 구현이다. 합의된 계약이 아니며, 이번 작업에서 응답 코드는 바꾸지 않았다.

- 현재 기본 배송지에 `defaultAddress: false`를 보내면 `400`, code `4015`다. 스키마는 활성 기본 배송지 0건을 허용한다.
- 없는 `addressId`는 `400`, code `4000`이다. 404 코드 대역이 없어 기존 400을 쓴다.
- 회원 행이 없을 때의 `404`/`4200`은 제안이다. 400은 `4000`, 401은 `4100`, 임시 403은 `4300`이라 비어 있는 404 자리에 `4200`을 두었다. 본인 프로필 조회는 이 번호로 바꾸지 않았고, 회원 행이 없으면 여전히 번호 없는 서버 오류다. 공개 프로필만 없는 회원, 정지, 탈퇴를 같은 `404`/`4200`으로 반환한다.

#### 검증 기록

| 구분 | 결과 |
|---|---|
| 이전 자동 테스트 | `AddressServiceTest` 7건, `AddressAccessTest` 3건, `RequestDtoBindingTest` 6건, `UserServiceApplicationTests` 1건. 등록·수정·삭제, 미인증 `401`, 타인 `403`, 다른 회원 `addressId` 거절, 기본 배송지 삭제 `400`/`4014`, 거절 후 값 유지 |
| 이전 MySQL | `AddressLocalMysqlTest` 3건. `127.0.0.1:13306` 스키마 `member`. 이번 픽스처만 삭제 |
| 이전 확인 | 빈 `member_pr_check`에 `member-init.sql`을 한 번 적용했다. 테이블 7개, `shipping_address` 포함, 약관 4건, 프로시저 없음. `member_boot_check`에는 `shipping-address.sql`만 적용했다. 회원 1건과 약관 4건은 그대로고 배송지 행은 0이다. `member-init.sql`은 다시 실행하지 않았다. `member` 6건은 그대로다. 같은 복사 계정으로 `local` `bootRun`, Tomcat `55099`, Swagger `200`. 등록 `201`, 목록 `200`, 수정 `200`에서 `addressDetail`은 `2층`이고 나머지 필드는 유지, 재조회 `200`, 기본이 아닌 주소 삭제 `204` 후 목록에서 제외, 기본 배송지는 남음. 기본 삭제 `400`/`4014`, `deleted_at`은 비어 있고 목록에 남음. 미인증 `401`/`4103`. 다른 `userId`와 다른 회원 `addressId`는 `403`/`4300`이고 그 주소 값과 기본 여부는 유지. 확인 후 복사 스키마는 삭제했다. `member_boot_check.shipping_address` 빈 테이블은 남겼다. 원본 비밀번호는 쓰지 않았다 |
| 이번 확인 | 새 컨테이너 MySQL 8.0.46 `127.0.0.1:13316`, 스키마 `member_addr_lock`에 `member-init.sql`을 한 번 적용했다. 테이블 7개, 약관 4건, 프로시저 없음, 배송지 0건. 기존 `user-signup-mysql`은 시작하지 않았다. `./gradlew test` 80건 통과, 실패 0, 건너뜀 0. `./gradlew localMysqlTest --tests com.spark.user.address.AddressLocalMysqlTest --tests com.spark.user.address.AddressOverlapLocalMysqlTest` 7건 통과, 실패 0, 건너뜀 0. `AddressLocalMysqlTest` 5건은 등록 `201`, 목록 `200`, 수정 `200`, 비기본 삭제 `204`와 목록 제외, 기본 삭제 `400`/`4014`, 미인증 `401`/`4103`, 다른 `userId`와 다른 회원 `addressId` `403`/`4300`, 기본 해제 `400`/`4015`, 없는 배송지 `400`/`4000`, 회원 부재 `404`/`4200`이다. `AddressOverlapLocalMysqlTest`는 서로 다른 트랜잭션이다. 첫 배송지 DML 직전에 한쪽을 붙잡고 `performance_schema.data_locks`에서 회원 행 `WAITING`이 1건인 것을 본 뒤에 풀었다. 순차 호출이 아니다. 상태를 남긴 실행은 잠금 대기 1, DELETE `204`, PATCH `400`/`4000`, 수령인 이름 `겹침`, `deleted_at` 유지, 목록 0건이었다. PATCH가 먼저 커밋되어 `200`이어도 DELETE `204` 뒤 `deleted_at`이 남고 목록이 비면 같은 테스트가 통과한다. 출력만 뺀 재실행도 통과했다. 기본 배송지 POST 두 건은 잠금 대기 1, 둘 다 `201`, 활성 행 2건, 활성 기본 배송지 1건이다. 픽스처는 지웠다. 확인 후 컨테이너는 삭제했다 |
| 권한 재확인 | 기존 `user-signup-mysql` `127.0.0.1:13306`의 `member_boot_check`를 재사용했다. SQL은 다시 적용하지 않았다. 로컬 전용 계정은 `member_boot_check`의 `SELECT`, `INSERT`, `UPDATE`, `DELETE`와 `performance_schema.data_locks`의 `SELECT`만 가졌다. `./gradlew localMysqlTest --tests com.spark.user.address.AddressOverlapLocalMysqlTest` 2건 통과, 실패 0, 건너뜀 0. 회원 행 잠금 대기가 있었고 DELETE `204` 뒤 `deleted_at`이 남아 목록이 비었다. 기본 배송지 POST 두 건은 둘 다 `201`이고 활성 기본 배송지는 1건이었다. 이번 픽스처는 지웠다. `member` 회원 6건과 `member_boot_check`의 기존 회원 1건, 약관 4건은 그대로다. 확인 후 그 전용 계정은 지웠다. Dev·Prod 권한은 바꾸지 않았다 |
| 미검증 | 신규 가입 `201`, 팀원 PC 재현, 실제 Dev 배포. 이번 실행에서 `bootRun`과 Swagger는 반복하지 않았다 |

### 검증 기록

| 구분 | 결과 |
|---|---|
| 확인함 | `server.port: 0`, `forward-headers-strategy: framework`, springdoc 경로. 개인 `.env`는 유지하고 DB 접속값만 넣은 별도 실행. 접속 URL에 `serverTimezone=Asia/Seoul&characterEncoding=UTF-8`을 붙였다. 프로필 `local`, Eureka 꺼짐, `127.0.0.1:13306`의 `member_boot_check`. Tomcat `51963`에서 Swagger `200`, `/v3/api-docs` `200`, swagger-config의 `persistAuthorization`은 true. `GET /api/v1/terms` `200`, 약관 4건(SERVICE, PRIVACY, PAYMENT, MARKETING). 브라우저에서 토큰이 유지되는지는 확인하지 않았다. SQL은 다시 적용하지 않았다 |
| 이전 검증 | 기존 가입 계정 로그인 `200`, `Authorization: Bearer` 발급, 같은 토큰으로 본인 조회 `200`. `./gradlew test` 62건 통과, 실패 0, 건너뜀 0. 관련 코드 변경이 없어 반복하지 않았다 |
| 미검증 | 신규 가입 `201`, 브라우저에서 Swagger 토큰 유지, 팀원 PC 재현, 이번 변경 뒤의 세 프로필 기동, 실제 Dev·Prod 배포, Prod Eureka 등록, Gateway 호출. Dev·Prod Secret 값 |
| 배포 담당자 | 당시 문서 작업의 기록이다. 현재 `Deploy-Dev`와 `Deploy-Prod`는 모두 활성이다 |

### 5. Eureka 등록까지 테스트

회원 앱만으로 가입과 로그인을 끝낸 뒤 진행한다. 이 단계에서는 메일을 다시 보내지 않고 가입도 반복하지 않는다.

1. 별도 Eureka 서버를 `8761`에 띄운다. 이 저장소는 서버를 포함하지 않는다.
2. `.env`에서 `EUREKA_CLIENT_ENABLED=true`로 두고 `EUREKA_CLIENT_SERVICEURL_DEFAULTZONE`은 비우거나 `http://localhost:8761/eureka/`로 둔다. 공유 Dev 주소로 바꾸지 않는다.
3. 회원 앱을 다시 한 번 실행한다. DB와 JWT는 이전과 같다. SMTP는 이 확인에 쓰지 않는다.
4. 앱 로그의 `Tomcat started on port` 포트를 적는다.
5. `http://localhost:8761` 대시보드에서 `USER-SERVICE`가 `UP`인지 본다. 등록 포트가 4번의 Tomcat 포트와 같은지 본다.
6. 등록된 호스트와 그 포트로 `GET /api/v1/terms`를 호출한다. 기대는 `200`이다.

`JWT_ISSUER`는 이 재실행에서도 `http://user-service.local`이다. 등록 포트와 묶지 않는다.

### 6. Workbench

저장 결과는 새 접속을 만들지 않고, Workbench의 기존 접속에서 `DB_URL`의 스키마를 연다. `member` 테이블의 `member_uuid`를 본다. 비밀번호와 토큰 원문은 보지 않는다.

앱을 멈추면 프로세스는 종료되고 DB의 회원과 약관은 남는다. 다시 Run해도 초기 SQL은 다시 실행되지 않는다.

프론트가 API 주소를 환경변수로 받으면 그 값을 로그의 `Tomcat started on port` 주소로 둔다. Next.js에서 브라우저에 노출하는 값은 `NEXT_PUBLIC_`으로 시작한다. 예: `NEXT_PUBLIC_API_URL=http://127.0.0.1:<port>`. 주소를 바꾼 뒤 프론트 개발 서버를 다시 실행한다.

DB 없는 기존 테스트는 `standalone` 프로필로 유지한다. `./gradlew test`는 그 프로필의 테스트를 실행하고, 개발자가 지정한 회원 DB에는 연결하지 않는다. `localMysqlTest`는 초기 SQL이 이미 적용된 로컬 스키마가 있을 때만 실행한다. 이 테스트의 로컬 전용 계정은 그 스키마의 `SELECT`, `INSERT`, `UPDATE`, `DELETE`와 `performance_schema.data_locks`의 `SELECT`가 필요하다. 배송지 동시성 테스트가 앱 데이터소스로 그 테이블의 잠금 대기를 조회한다. Dev·Prod 계정에는 이 조회 권한을 넣지 않는다.

## 환경변수

local·dev·prod 포트는 공통 `server.port: 0`이다. `application-local.yml`, `application-dev.yml`, `application-prod.yml`은 이 포트를 다시 정하지 않는다. `.env`의 `SERVER_PORT`는 이 포트를 바꾸지 않는다. 프로세스 환경변수 `SERVER_PORT`가 있으면 그 포트를 쓴다. 활성 `Deploy-Prod`는 `SERVER_PORT`를 넘기지 않는다. 로컬 Eureka 등록은 `EUREKA_CLIENT_ENABLED=true`일 때만 하고, 주소 기본값은 `http://localhost:8761/eureka/`다. Dev 프로필의 기본 주소는 배포가 주입하는 `EUREKA_CLIENT_SERVICEURL_DEFAULTZONE`이고, 값이 없으면 `http://eureka:8761/eureka/`다. `local`은 `dev` 프로필을 켜지 않아 공유 Dev Eureka로 등록하지 않는다. Prod는 `http://eureka:8761/eureka/`에 등록하고 조회하며, 인스턴스 IP를 우선한다. 그 등록 설정은 `application-prod.yml`에 있다. Deploy-Prod 스크립트는 Eureka 환경변수를 다시 넣지 않는다.

로컬 `local`/`dev`는 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`를 읽는다. 워크플로 환경변수 `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`가 있으면 그 값이 우선한다. `DB_URL`이 없을 때 local·dev 기본값은 `jdbc:mysql://localhost:3306/member?serverTimezone=Asia/Seoul&characterEncoding=UTF-8`이고, 사용자 기본값은 `root`다. 비밀번호 기본값은 없다. `prod`는 URL 기본값이 없어서 비밀값이 없으면 기동하지 않는다. 로그인 JWT는 `JWT_SECRET_BASE64`, `JWT_ISSUER`, `JWT_AUDIENCE`, `JWT_ACCESS_TOKEN_TTL`이 모두 있을 때만 발급한다. 검증은 `JWT_SECRET_BASE64`, `JWT_ISSUER`, `JWT_AUDIENCE`가 있을 때 Spring Security가 HS256만 허용한다. `JWT_SECRET_BASE64`는 32바이트 이상 키의 표준 Base64이고 기본 비밀값은 없다. 형식이 아니거나 32바이트보다 짧으면 기동하지 않으며 값은 로그에 남지 않는다. 발급 설정이 하나라도 없으면 로그인 성공으로 응답하지 않는다. 비밀값이나 발급자, 대상이 없으면 보호 API는 401이다. 비어 있지 않은 `JWT_SECRET_BASE64`는 issuer, audience가 없어도 기동 때 형식과 디코딩 후 32바이트를 검사한다. 값이 비어 있으면 그 검사에서 기동을 막지 않는다. 만료 시간은 `JWT_ACCESS_TOKEN_TTL`이다. 로컬 예시와 `.env.example`은 `PT1H`다. Dev 유효 시간은 `application-dev.yml`의 `PT1H`다. Prod는 팀 합의대로 1시간이고, 배포 Secret `JWT_ACCESS_TOKEN_TTL_PROD`의 표기는 `PT1H`다. Deploy-Prod는 컨테이너를 바꾸기 전에 그 표기를 검사한다. 발급되면 로그인 200의 `Authorization` 응답 헤더로 전달한다. 약관 조회와 Swagger 화면에는 JWT가 필요 없다. 이미 받은 RS256 토큰은 거절되므로 다시 로그인한다. 활성 `Deploy-Dev`는 Dev Secret `JWT_SECRET_BASE64`를 컨테이너 환경변수 `JWT_SECRET_BASE64`로 넣는다. 발급자, 대상, 유효 시간은 `application-dev.yml`에 있다. 활성 `Deploy-Prod`는 Prod Secret `JWT_SECRET_BASE64_PROD`, `JWT_ISSUER_PROD`, `JWT_AUDIENCE_PROD`, `JWT_ACCESS_TOKEN_TTL_PROD`를 컨테이너 환경변수 `JWT_SECRET_BASE64`, `JWT_ISSUER`, `JWT_AUDIENCE`, `JWT_ACCESS_TOKEN_TTL`로 넣는다. 연결은 job 환경변수, SSH `envs`, 비어 있음 검사, `docker run -e`다. 비어 있음 검사는 `docker login`보다 먼저다. Prod `JWT_ACCESS_TOKEN_TTL`은 그 다음 `PT1H`인지 보고, 아니면 `docker rm`으로 컨테이너를 바꾸기 전에 실패한다. 이 TTL 검사는 JWT 서명 키의 Base64 형식·길이 검사가 아니다. 현재 Prod 스크립트에는 서명 키 형식·길이 검사가 없다. GitHub Secret 등록과 Dev·Prod 배포는 하지 않았다. Secret이 없으면 `main` 머지의 운영 배포는 기존 컨테이너를 지우기 전에 실패한다. 서명 키는 형식만 잘못되어도 그 검사에서 걸리지 않는다.

SMTP는 `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`, `MAIL_SMTP_STARTTLS`를 읽는다. 호스트가 없으면 메일을 보내지 않는다. 계정이 있으면 `MAIL_SMTP_STARTTLS=true`가 아니면 기동하지 않는다. `Deploy-Dev`는 `application-dev.yml`의 `smtp.gmail.com`, `587`, `true`를 쓰고, 계정·발신 주소·앱 비밀번호를 Secret으로 넣는다. `Deploy-Prod`는 `application-prod.yml`의 같은 Gmail SMTP를 쓰고, `MAIL_USERNAME_PROD`, `MAIL_PASSWORD_PROD`, `MAIL_FROM_PROD`를 컨테이너 `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`으로 넣는다.

`JWT_SECRET_BASE64`는 회원 서비스 컨테이너에 전달한다. Gateway가 토큰을 직접 검증하면 같은 환경의 비밀값, `JWT_ISSUER`, `JWT_AUDIENCE`가 필요하다. 이 저장소는 Gateway 설정과 배포 Secret을 바꾸지 않는다.

Gateway 내부 토큰 헤더는 `X-Internal-Token`이다. HS256 `sub`는 회원 UUID다. 공유 Dev는 GitHub Secret `GATEWAY_INTERNAL_TOKEN_SECRET_DEV`를 회원 서비스 컨테이너 환경변수 `GATEWAY_INTERNAL_TOKEN_SECRET`으로 넣는다. 빈 값 검사는 `docker rm`보다 먼저다. 시크릿이 있으면 소스에 있는 로컬 키로 검증하지 않는다. 헤더가 없는 직접 호출은 기존 회원 UUID 경로를 유지한다. 헤더가 있으면 그 `sub`가 기존 회원 UUID와 같아야 하고, 아니면 `401`/`4105`다. Prod는 조직 Secret `GATEWAY_INTERNAL_TOKEN_SECRET_PROD`를 컨테이너 `GATEWAY_INTERNAL_TOKEN_SECRET`으로 넣는다. 빈 값 검사는 `docker login`보다 먼저다. 값과 Gateway가 맞출 항목은 `docs/email-login-access.md`에 있다. 비밀값 원문은 적지 않는다.

Secret 이름은 아래다. 값은 GitHub Actions에만 둔다.

| 용도 | Dev Secret | Prod Secret |
|---|---|---|
| DB URL | `SPRING_DATASOURCE_URL` | `DB_URL_PROD` |
| DB 사용자 | `SPRING_DATASOURCE_USERNAME` | `DB_USERNAME_PROD` |
| DB 비밀번호 | `SPRING_DATASOURCE_PASSWORD` | `DB_PASSWORD_PROD` |
| 발신 계정 | `MAIL_USERNAME` | `MAIL_USERNAME_PROD` |
| 앱 비밀번호 | `MAIL_PASSWORD` | `MAIL_PASSWORD_PROD` |
| 발신 주소 | `MAIL_FROM` | `MAIL_FROM_PROD` |
| JWT 비밀값 | `JWT_SECRET_BASE64` | `JWT_SECRET_BASE64_PROD` |
| 발급자 | `JWT_ISSUER` | `JWT_ISSUER_PROD` |
| 대상 | `JWT_AUDIENCE` | `JWT_AUDIENCE_PROD` |
| 유효 시간 | `JWT_ACCESS_TOKEN_TTL` | `JWT_ACCESS_TOKEN_TTL_PROD` |
| Gateway 내부 토큰 | `GATEWAY_INTERNAL_TOKEN_SECRET_DEV`. 컨테이너 환경변수는 `GATEWAY_INTERNAL_TOKEN_SECRET` | `GATEWAY_INTERNAL_TOKEN_SECRET_PROD` |
| Google Client ID | `GOOGLE_CLIENT_ID` | `GOOGLE_CLIENT_ID` |
| Stripe 비밀키 | `STRIPE_SECRET_KEY` | `STRIPE_SECRET_KEY` (같은 저장소 Secret) |
| Stripe 복귀 주소 | 선택 `STRIPE_CONNECT_RETURN_URL`. 없으면 dev 기본 URL | yml 기본 URL. URL Secret은 넘기지 않음 |
| Stripe 갱신 주소 | 선택 `STRIPE_CONNECT_REFRESH_URL`. 없으면 복귀 URL + `?stripe=refresh` | yml 기본 URL. URL Secret은 넘기지 않음 |

Google ID 토큰 audience는 로컬, Dev, Prod가 모두 환경변수 `GOOGLE_CLIENT_ID`를 읽는다. 저장소 Secret `GOOGLE_CLIENT_ID`는 이미 등록되어 있고, `Deploy-Dev`와 `Deploy-Prod`가 그 값을 컨테이너 환경변수 `GOOGLE_CLIENT_ID`로 넣는다. `_DEV`, `_PROD`로 나누지 않고 `vars.*`도 쓰지 않는다. 프론트 `AUTH_GOOGLE_ID`는 그 값과 같아야 한다. Client Secret은 회원 서비스와 Gateway에 넣지 않는다. 로컬은 저장소 루트 `.env`의 `GOOGLE_CLIENT_ID`를 쓴다. 로컬 값이 없으면 앱과 이메일 가입·로그인은 기동하고, Google 인증은 성공으로 처리하지 않는다. 값은 저장소, 로그, 문서에 적지 않는다.

DB URL은 컨테이너에서 열리는 주소이고 스키마는 `user`다. 앱은 외부에서 주입한 전체 JDBC URL을 쓴다. Dev·Prod Secret에는 `serverTimezone=Asia/Seoul&characterEncoding=UTF-8`을 포함한 전체 URL을 넣는다. Dev 예시는 `jdbc:mysql://mysql/user?serverTimezone=Asia/Seoul&characterEncoding=UTF-8`이다. 이 예시를 워크플로 파일에 적지 않는다. 활성 Dev 잡은 `SPRING_DATASOURCE_URL`, 활성 Prod 잡은 `DB_URL_PROD`다. Docker Hub와 Prod SSH는 Organization Secret `DOCKER_USERNAME`, `DOCKER_PASSWORD`, `HOST_EC2`, `EC2_KEY`를 쓴다. Kafka Secret은 넣지 않는다. Prod Eureka 주소는 `application-prod.yml`의 `http://eureka:8761/eureka/`다. Deploy-Prod 스크립트는 그 주소를 컨테이너 환경변수로 다시 넣지 않는다.

## 배포

가이드 `docs/cicd-log-guide.md`는 `develop` 머지 때 Dev, `main` 머지 때 Prod다. `Deploy-Dev`는 활성이다. 배포 잡은 SQL을 실행하지 않는다. 이미 테이블이 있는 Dev `user`에는 `member-init.sql`을 다시 적용하지 않는다. `docker run`은 `SPRING_PROFILES_ACTIVE=dev`, DB, 메일 계정·발신 주소·앱 비밀번호, `JWT_SECRET_BASE64`, `GOOGLE_CLIENT_ID`를 넣는다. Gateway 내부 토큰은 GitHub Secret `GATEWAY_INTERNAL_TOKEN_SECRET_DEV`를 컨테이너 환경변수 `GATEWAY_INTERNAL_TOKEN_SECRET`으로 넣는다. `JWT_ISSUER`, `JWT_AUDIENCE`, `JWT_ACCESS_TOKEN_TTL`은 `application-dev.yml`에 있다. Stripe 비밀키는 비어 있지 않을 때만 넘긴다. Dev 러너는 `self-hosted`, `Windows`, `X64`이고 Docker 네트워크는 `spharos`다. 네트워크가 없으면 그 job이 만든다.

`Deploy-Prod`는 `main` 머지 때 활성이다. Ubuntu EC2에서 `spharos` 네트워크의 Docker로 `prod` 프로필을 실행한다. `prod`는 데이터소스와 JPA `validate`를 켠다. Swagger는 끈다. 컨테이너 기동은 스키마 SQL을 실행하지 않는다. 활성 잡은 `SERVER_PORT`를 넘기지 않고, 포트는 공통 `server.port: 0`이다. Eureka 등록은 `application-prod.yml`에 있고, 스크립트는 그 값을 환경변수로 다시 넣지 않는다. 성공 판정은 컨테이너가 실행 중인지다. Gateway `GET /api/v1/terms` 확인은 이 스크립트에 없다. 스크립트는 `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`, `JWT_SECRET_BASE64`, `JWT_ISSUER`, `JWT_AUDIENCE`, `JWT_ACCESS_TOKEN_TTL`, `GATEWAY_INTERNAL_TOKEN_SECRET`, `GOOGLE_CLIENT_ID`, `STRIPE_SECRET_KEY`를 넘긴다. Prod 유효 시간은 팀 합의대로 1시간이다. `JWT_ACCESS_TOKEN_TTL`이 `PT1H`가 아니면 컨테이너를 바꾸기 전에 실패한다. 이 검사는 서명 키 Base64 형식·길이 검사가 아니다. SMTP 호스트·포트·STARTTLS는 `application-prod.yml`의 `smtp.gmail.com`, `587`, `true`다.

`docs/sql/member-init.sql`은 배포 잡이 실행하지 않는다. `USE`가 없고, 실행 전에 선택한 빈 스키마에만 적용한다. `docs/sql/email-verification-limit.sql`도 배포 잡이 실행하지 않는다. `USE member`가 있는 `docs/sql/member-schema.sql`은 Dev·Prod의 `user` 데이터베이스에 실행하지 않는다. 빈 로컬 DB는 `docs/sql/member-init.sql`을 한 번 실행한다. 테이블이 있는 로컬 DB는 `docs/sql/member-social-account.sql`만 실행한다. 공유 Dev `user`에는 `docs/sql/member-social-account.sql`이 이미 적용되어 `member_social_account` 테이블과 이메일 용도 `SOCIAL_SIGNUP`이 있다. 그 파일과 `docs/sql/member-init.sql`은 공유 Dev에서 다시 실행하지 않는다. 이미 테이블이 있는 Dev의 정산 테이블은 배포 전에 사람이 `docs/sql/member-stripe-account.sql`을 적용한다. 배송지 지역 컬럼은 `shipping-address-region.sql`이다. 배포 잡은 그 SQL을 실행하지 않는다. 이미 적용된 환경은 재실행이 필요 없고, 이번 CHECK 교체는 미적용이거나 DROP 뒤 ADD가 실패한 환경용 패치다. 테이블이 0개인 Prod `user`에는 `docs/sql/member-init.sql`만 한 번 적용한다. 그 파일이 회원, 소셜, 배송지, Stripe 테이블과 약관 4건을 만든다. `member-social-account.sql`을 Prod에 따로 실행하지 않는다. 이미 테이블이 있는 Dev `user`에는 `member-init.sql`과 `member-social-account.sql`을 다시 실행하지 않는다. 배포 잡은 SQL을 실행하지 않는다. 더미 회원과 배송지 행은 초기 SQL에 넣지 않는다. 배송지 더미가 필요하면 Dev에서 `shipping-address-region.sql`이 끝난 뒤에 별도 스크립트로 넣는다.

이미지는 `user-service`다. 이 저장소에는 Config Server 클라이언트가 없고, 위 Secret을 `docker run -e`로 전달한다.

### HS256 배포

활성 `Deploy-Prod`는 Prod Secret `JWT_SECRET_BASE64_PROD`를 컨테이너 환경변수 `JWT_SECRET_BASE64`로 넣는다. 연결은 job 환경변수, SSH `envs`, `: "${JWT_SECRET_BASE64:?JWT secret missing}"`, `docker run -e JWT_SECRET_BASE64`다. 이 필수값 검사는 `docker login`보다 먼저다. Secret이 없으면 잡은 실패하고 기존 컨테이너는 지우지 않는다. 현재 스크립트에는 JWT 서명 키의 Base64 형식·길이 검사가 없다. `JWT_ISSUER_PROD`, `JWT_AUDIENCE_PROD`는 컨테이너 `JWT_ISSUER`, `JWT_AUDIENCE`로 넘긴다. 연결은 job 환경변수, SSH `envs`, 비어 있음 검사, `docker run -e`다. `JWT_ACCESS_TOKEN_TTL_PROD`는 컨테이너 `JWT_ACCESS_TOKEN_TTL`로 넘긴다. 팀 합의에 따라 Prod 유효 시간은 1시간이고 배포 표기는 `PT1H`다. 빈 값 검사 바로 다음에 그 표기인지 본다. `PT1H`가 아니면 `docker rm`으로 컨테이너를 바꾸기 전에 실패하고, 오류 메시지에는 입력값을 넣지 않는다. `application-prod.yml`에는 발급자, 대상, 유효 시간을 적지 않는다. 발급과 검증 빈은 비밀값·발급자·대상이 모두 있을 때만 생긴다.

`Deploy-Dev`는 활성이다. Dev Secret `JWT_SECRET_BASE64`를 컨테이너 환경변수 `JWT_SECRET_BASE64`로 넣는다. 발급자, 대상, 유효 시간은 `application-dev.yml`에 있다.

Secret 등록과 배포 검증은 하지 않았다.

- GitHub Secret `JWT_SECRET_BASE64`, `JWT_SECRET_BASE64_PROD`는 등록하지 않았다. 값은 32바이트 이상 키의 표준 Base64다. 로컬 `.env`의 키와 분리한다. 저장소와 이 문서에는 값을 적지 않는다.
- Dev 잡 활성화, Dev 배포, Prod 배포, Gateway 경유 호출, 머지는 하지 않았다. 이 항목은 미검증이다.
- `JWT_SECRET_BASE64_PROD`가 없으면 다음 `main` 머지의 Deploy-Prod는 `docker login` 전에 실패하고 기존 컨테이너를 지우지 않는다. 현재 스크립트는 표준 Base64와 32바이트 길이를 검사하지 않는다. 형식만 잘못된 값이 있으면 검사는 통과하고 컨테이너를 바꾼 뒤 기동에서 실패할 수 있다.
- `JWT_ACCESS_TOKEN_TTL_PROD`가 `PT1H`가 아니면 Deploy-Prod는 `docker rm` 전에 실패한다. 오류에는 입력값을 넣지 않는다. 이 검사는 서명 키 Base64 형식·길이 검사가 아니다.
- Secret을 컨테이너에 넣기 전에는 그 환경의 로그인 발급이 연결되지 않고 보호 API는 401이다.
- Gateway가 토큰을 직접 검증하면 같은 환경의 HS256 비밀값, issuer, audience가 필요하다. Gateway 저장소와 배포 Secret은 바꾸지 않았다. 강사 예제 필터가 요구하는 `type=access`, `jti`, `loginId`, Redis 폐기 조회, 내부 토큰은 이 토큰에 없다.
- 기존 RS256 토큰은 거절된다. 사용자는 다시 로그인한다.
- 남은 항목은 프론트 서버의 HS256 대응, 실제 운영 Secret 등록과 배포 검증이다. 프론트 저장소는 수정하지 않았고 종단 간 로그인은 확인하지 않았다. 운영 키와 운영 컨테이너는 이번 확인에 쓰지 않았다.

### HS256 검증

| 구분 | 결과 |
|---|---|
| 자동 테스트 | `./gradlew test` 89건 통과, 실패 0, 건너뜀 0. 잘못된 `JWT_SECRET_BASE64`만 있고 issuer·audience가 없으면 기동이 실패하고 키 원문은 실패 문구에 없다. 빈 비밀값은 기동한다. `EmailLoginNotConnectedTest`는 HS256 비밀값을 빈 값으로 고정하고, 미연결 예외와 보호 API `401`/`4103`을 유지했다 |
| 로컬 MySQL | 기존 `user-signup-mysql` `127.0.0.1:13306`의 `member_boot_check`를 다시 시작했다. 새 컨테이너와 초기 SQL은 없다. 이번 라운드에서 `protectedResourcesRejectAnonymousOtherMembersAndAdmin`은 반복하지 않았다. 이전 확인은 PATCH `200` 뒤 GET 닉네임 `changed`, 미인증 `401`/`4103`, 타인 `403`/`4300`이다 |
| HS256 로그인 | 같은 DB에서 `loginWithStoredHashReadsOwnProfile` 1건 통과, 실패 0, 건너뜀 0. 로그인 `200`, 응답 헤더 `Authorization`은 `Bearer`, 본문에 토큰 없음, 헤더 `alg`는 HS256, 본인 조회 `200`. 픽스처 삭제 후 `login-access-it-` 회원은 0건이다. 확인 후 기존 컨테이너는 멈췄다 |
| 로컬 절차 | macOS는 `bash ./gradlew bootRun`, Windows PowerShell은 `.\gradlew.bat bootRun`이다. 키 생성은 [로컬 JWT 비밀값](#로컬-jwt-비밀값)의 macOS `openssl`과 Windows PowerShell이다. 이번 라운드에서 `bootRun`과 Swagger는 반복하지 않았다 |
| 배포 전 키 검사 | 현재 `Deploy-Prod` 스크립트는 서명 키 값이 비었는지만 본다. 표준 Base64와 32바이트 길이 검사는 없다. 이전 스크립트에서 빈 값, 잘못된 Base64, 31바이트를 거절한 기록은 이 파일에 남아 있지 않다 |
| 배포 전 TTL 검사 | `Deploy-Prod`의 `JWT_ACCESS_TOKEN_TTL` 빈 값 검사 다음 `PT1H` 비교를 로컬 bash로 확인했다. `PT1H`는 통과했다. 빈 값, `1h`, `PT0S`, 음수 `-PT1H`, `PT60M`은 거절했고 `docker rm`에 도달하지 않았다. 거절 메시지에 입력값은 없었다. AWS 배포는 하지 않았다 |
| 미검증 | 프론트 서버의 HS256 대응과 종단 간 로그인. 실제 운영 Secret 등록과 Dev·Prod 배포. Gateway 경유 호출, 머지 |
