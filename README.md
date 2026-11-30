# user-service

ReSpark 회원 서비스다. 회원, 이메일 인증, 약관, 배송지, 정산 계좌, 프로필 카드, 신고, 월간 멤버십, 관리자 계정을 다룬다.

`GET /api/v1/terms`는 시행 중인 약관 기준정보와 HTML 주소(`contentUrl`)를 조회한다. 약관 HTML 게시는 후속이다. `POST /api/v1/auth/signup`은 확인 200의 일회용 증표가 있는 요청만 회원, 비밀번호 해시, 약관 동의를 한 트랜잭션으로 저장한다. 발송 201에는 증표가 없다. 닉네임은 서버가 만들어 응답에 넣는다. 요청·응답 예시는 `docs/email-signup-api-examples.md`에 있다. 로그인, 소셜 가입, JWT는 아직 저장하지 않는다. 가입 후 자동 로그인과 메인(`/`) 이동은 이슈 #6의 인증 발급을 연결하는 후속 작업이다. `MAIL_HOST`가 있으면 SMTP로 인증번호를 보내고, 없으면 발송은 실패하고 챌린지는 롤백된다. Dev SMTP 값과 Config Client는 아직 없다. 회원 원장 엔티티는 `member` 테이블에 매핑한다.

SIGNUP 이메일 인증만 아래 제한을 적용한다. 수는 팀 합의 전 로컬 검증용 임시값이다.

- 같은 이메일 재발송 간격: 60초
- 같은 이메일 시간당 발송: 5회
- 잘못된 인증번호: 5회 실패 후 15분 잠금. 재발송만으로는 실패 횟수가 초기화되지 않는다.
- 인증번호 유효 시간: 10분. 명세에 없어 임시값이다. 15분 잠금이 끝나는 시점에는 그 전에 받은 번호가 만료되므로, 잠금 해제 후 새 번호를 받아 확인한 `verificationToken`으로 가입한다.
- 공개 이메일 인증은 `SIGNUP`만 처리한다. `PASSWORD_RESET`, `PASSWORD_CHANGE`, `WITHDRAW`는 `400`/`4012`로 거절하고 메일을 보내지 않는다.
- 신규 이메일 가입 비밀번호는 10~20자이며 숫자, 영문 대문자, 영문 소문자, 특수문자(`! ~ - * ^`) 중 3종류 이상이어야 한다. 규칙에 맞지 않으면 해시하기 전에 `400`/`4013`로 거절한다. UTF-8 기준 72바이트를 넘으면 해시하기 전에 `400`/`4011`로 거절한다. 로그인, 비밀번호 변경, 재설정에는 이 규칙을 적용하지 않는다.

제한에 걸리면 `429`이고 내부 코드는 `9000`(재발송 간격), `9001`(시간당 발송), `9002`(인증 시도)이다. 중복 이메일 `409`/`4009`는 409 코드 대역 합의 전 임시 번호다. 이메일 가입의 닉네임 충돌은 새 후보로 다시 저장한다. 한도 테이블은 `docs/ReSpark.sql`에 없다. 로컬 DB는 `docs/sql/member-schema.sql` 다음에 `docs/sql/email-verification-limit.sql`을 적용한다. 이미 스키마가 있는 로컬 DB는 뒤 파일만 적용한다. 공유 Dev·Prod DB에는 실행하지 않는다.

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

로컬 DB 프로필은 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`를 읽는다. URL 기본값은 `jdbc:mysql://localhost:3306/member`이고, 사용자 기본값은 `root`다. 비밀번호 기본값은 없다. SMTP는 `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`, `MAIL_SMTP_STARTTLS`를 읽는다. 호스트가 없으면 메일을 보내지 않는다. 계정을 사용하는 Dev SMTP는 `MAIL_SMTP_STARTTLS=true`가 필수다. 값이 없거나 `true`가 아니면 애플리케이션이 기동하지 않는다. 계정이 없는 로컬 수신함은 STARTTLS 없이 보낼 수 있다. 예시는 `.env.example`에 있다. Dev 환경의 실제 SMTP 값과 Config Client 연결은 아직 없다.

배포 워크플로는 Dev DB Secret `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`와 Prod DB Secret `DB_URL_PROD`, `DB_USERNAME_PROD`, `DB_PASSWORD_PROD`를 컨테이너에 넘긴다. Docker Hub와 Prod SSH는 Organization Secret `DOCKER_USERNAME`, `DOCKER_PASSWORD`, `HOST_EC2`, `EC2_KEY`를 사용한다.

Secret 값은 이 문서와 소스에 적지 않는다. `prod` 프로필은 아직 데이터소스를 켜지 않는다.

## 배포

`Deploy-Dev` job은 워크플로에서 주석 처리되어 있다. `develop` 머지만으로 Dev 자동 배포를 기대할 수 없다. `main` 머지 시 `Deploy-Prod`는 활성이다. `prod` 프로필은 데이터소스를 켜지 않으므로 Prod DB 연결은 별도 배포 작업이다. 이미지는 `user-service`다. 절차 문서는 `docs/cicd-log-guide.md`다. 가이드의 Dev 배포 설명은 주석 처리된 job과 다르다.
