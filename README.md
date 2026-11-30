# user-service

ReSpark 회원 서비스다. 회원, 이메일 인증, 약관, 배송지, 정산 계좌, 프로필 카드, 신고, 월간 멤버십, 관리자 계정을 다룬다.

`GET /api/v1/terms`는 시행 중인 약관 기준정보와 HTML 주소(`contentUrl`)를 조회한다. `POST /api/v1/auth/signup`은 SIGNUP 확인에서 받은 일회용 증표가 있는 요청만 회원, 비밀번호 해시, 약관 동의를 한 트랜잭션으로 저장한다. 증표 요청·응답 예시는 `docs/email-signup-api-examples.md`에 있다. 공유 명세 확정은 팀 합의 전이다. `POST /api/v1/auth/login`은 가입 때 저장한 비밀번호 해시와 회원 상태를 확인한 뒤에만 RS256 JWT를 발급한다. `sub`는 회원 UUID다. 서명 키, 발급자, 대상, 유효 시간은 외부 설정 `JWT_PRIVATE_KEY`, `JWT_PUBLIC_KEY`, `JWT_ISSUER`, `JWT_AUDIENCE`, `JWT_ACCESS_TOKEN_TTL`이다. 개인키는 회원 서비스에만 둔다. 응답 본문은 공통 프로필이고 토큰은 넣지 않는다. 이 브랜치의 1차 연동은 로그인 200의 `Authorization` 응답 헤더에 `Bearer <accessToken>`을 둔다. 프론트는 그 값을 다음 요청의 `Authorization`에 그대로 보낸다. 쿠키는 쓰지 않고, Dev/Prod 키 기본값은 두지 않는다. 발급 설정이 없으면 성공 프로필을 반환하지 않는다. 본인 조회는 같은 `Authorization` 값으로 검증한다. 연동 메모는 `docs/email-login-access.md`다. `GET /api/v1/users/{userId}`는 검증된 회원 UUID와 경로 userId가 같을 때만 저장 프로필을 반환한다. `PATCH`·`DELETE /api/v1/users/{userId}`, 배송지, 정산 계좌도 로그인이 필요하고 경로의 회원 UUID가 토큰과 같아야 한다. 수정·탈퇴·배송지·정산 계좌는 아직 저장하거나 삭제하지 않는다. 다른 회원 리소스는 `403`/`4300`이고, 관리자 조회 거절은 `403`/`4301`이다. 403 코드 대역은 합의 전 임시 번호라 공유 명세에는 넣지 않는다. `GET /api/v1/admin/{userId}`는 관리자 권한 계약이 없어 열지 않는다. 토큰 없이 열리는 인증 경로는 `POST /api/v1/auth/signup`과 `POST /api/v1/auth/login`뿐이다. 소셜 가입·로그인, 비밀번호 변경·재설정은 열지 않는다. 비밀번호 재설정의 공개 범위는 재설정 증표와 함께 구현할 때 정한다. 소셜 가입과 소셜 로그인은 아직 저장하지 않는다. 로그아웃, 갱신, 가입 후 자동 로그인은 연결하지 않았다. `MAIL_HOST`가 있으면 SMTP로 인증번호를 보내고, 없으면 발송은 실패하고 챌린지는 롤백된다. Dev SMTP 값과 Config Client는 아직 없다. 회원 원장 엔티티는 `member` 테이블에 매핑한다.

SIGNUP 이메일 인증만 아래 제한을 적용한다. 수는 팀 합의 전 로컬 검증용 임시값이다.

- 같은 이메일 재발송 간격: 60초
- 같은 이메일 시간당 발송: 5회
- 잘못된 인증번호: 5회 실패 후 15분 잠금. 재발송만으로는 실패 횟수가 초기화되지 않는다.
- 인증번호 유효 시간: 10분. 명세에 없어 임시값이다. 15분 잠금이 끝나는 시점에는 그 전에 받은 번호가 만료되므로, 잠금 해제 후 새 번호를 받아 확인한 `verificationToken`으로 가입한다.
- 공개 이메일 인증은 `SIGNUP`만 처리한다. `PASSWORD_RESET`, `PASSWORD_CHANGE`, `WITHDRAW`는 `400`/`4012`로 거절하고 메일을 보내지 않는다.
- 가입 비밀번호는 UTF-8 기준 72바이트를 넘으면 해시하기 전에 `400`/`4011`로 거절한다. 10~20자와 문자 조합 규칙은 정하지 않았다.

제한에 걸리면 `429`이고 내부 코드는 `9000`(재발송 간격), `9001`(시간당 발송), `9002`(인증 시도)이다. 중복 이메일 `409`/`4009`, 중복 닉네임 `409`/`4010`은 409 코드 대역 합의 전 임시 번호다. 한도 테이블은 `docs/ReSpark.sql`에 없다. 로컬 DB는 `docs/sql/member-schema.sql` 다음에 `docs/sql/email-verification-limit.sql`을 적용한다. 이미 스키마가 있는 로컬 DB는 뒤 파일만 적용한다. 공유 Dev·Prod DB에는 실행하지 않는다.

## 주요 기능

- `POST /api/v1/email/verifications`
- `POST /api/v1/auth/signup`, `/login`, `/social/signup`, `/social/login`, `/logout`, `/password/reset`, `PATCH /password`
- `GET`, `PATCH`, `DELETE /api/v1/users/{userId}`
- `POST`, `GET /api/v1/users/{userId}/address`, `/account`
- `GET /api/v1/terms`, `GET /api/v1/admin/{userId}`

## 기술 스택

- Java 17
- Spring Boot 4.0.10
- springdoc-openapi 3.2.0
- Gradle 9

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
├── terms/
└── admin/
```

각 도메인은 `controller`, `service`, `dto/request`, `dto/response`로 나눈다. 회원, 약관, 이메일 인증은 `entity`와 `repository`도 둔다.

## 실행 방법

기본 기동은 `standalone` 프로필이다. DB와 Config 서버 없이 Swagger만 본다. 포트는 8080이다.

```text
gradlew.bat bootRun
```

로컬 MySQL에 연결할 때는 `dev` 프로필을 켠다. `local` 프로필은 `dev`와 같다. `DB_PASSWORD`가 없으면 기동하지 않는다.

```text
set DB_PASSWORD=로컬_비밀번호
gradlew.bat bootRun --args="--spring.profiles.active=dev"
```

- Swagger UI: `http://localhost:8080/swagger-ui.html`
- OpenAPI: `http://localhost:8080/v3/api-docs`

포트를 바꾸려면 `SERVER_PORT`를 지정한다.

## 환경변수

로컬 DB 프로필은 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`를 읽는다. URL 기본값은 `jdbc:mysql://localhost:3306/member`이고, 사용자 기본값은 `root`다. 비밀번호 기본값은 없다. SMTP는 `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`, `MAIL_SMTP_STARTTLS`를 읽는다. 호스트가 없으면 메일을 보내지 않는다. 로그인 JWT는 `JWT_PRIVATE_KEY`, `JWT_PUBLIC_KEY`, `JWT_ISSUER`, `JWT_AUDIENCE`, `JWT_ACCESS_TOKEN_TTL`이 모두 있을 때만 발급·검증한다. 하나라도 없으면 로그인 성공으로 응답하지 않는다. 발급되면 로그인 200의 `Authorization` 응답 헤더로 전달한다. 예시는 `.env.example`에 있다. Dev 환경의 실제 SMTP 값, JWT 키, Config Client 연결은 아직 없다.

배포 워크플로는 Dev DB Secret `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`와 Prod DB Secret `DB_URL_PROD`, `DB_USERNAME_PROD`, `DB_PASSWORD_PROD`를 컨테이너에 넘긴다. Docker Hub와 Prod SSH는 Organization Secret `DOCKER_USERNAME`, `DOCKER_PASSWORD`, `HOST_EC2`, `EC2_KEY`를 사용한다.

Secret 값은 이 문서와 소스에 적지 않는다. `prod` 프로필은 아직 데이터소스를 켜지 않는다.

## 배포

`Deploy-Dev` job은 워크플로에서 주석 처리되어 있다. `develop` 머지만으로 Dev 자동 배포를 기대할 수 없다. `main` 머지 시 `Deploy-Prod`는 활성이다. `prod` 프로필은 데이터소스를 켜지 않으므로 Prod DB 연결은 별도 배포 작업이다. 이미지는 `user-service`다. 절차 문서는 `docs/cicd-log-guide.md`다. 가이드의 Dev 배포 설명은 주석 처리된 job과 다르다.
