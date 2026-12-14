# AI 작업 로그

## 2026-11-26

- 기준 DB는 `docs/ReSpark.sql`이다. 회원, 인증, 약관, 배송지, 계좌, 프로필 카드, 신고/제재, 멤버십, 관리자 스키마를 현재 기준으로 둔다.
- 팀 룰, `docs/backend-config`, 회원 서비스 룰(`.cursor/rules/member-service.mdc`) 세팅을 마쳤다.
- 다음 단계는 새 레포에 `.cursor`, `.github`, `docs`, `.gitignore`를 세팅하고 push한 뒤, 1차 API 껍데기와 DTO 작업이다.

### 워크플로 검수와 Swagger 껍데기

- `docs/backend-config/src`는 예외 응답 필드와 패키지 형태만 참고했다. `core` 패키지와 기존 ErrorCode 번호는 가져오지 않았다.
- `.github/workflows/gradle.yml`의 트리거와 `CI-CD`, `Deploy-Dev`, `Deploy-Prod` 구조는 유지했다. 배포 Job 조건에 merge 성공과 `CI-CD` 성공을 함께 넣어, 머지되지 않은 PR close나 이미지 빌드 실패 때 배포가 나가지 않게 했다.
- 루트에 Dockerfile, Gradle 빌드 파일이 없어 `docker build`가 실패하는 상태였다. `user-service`용 Gradle 프로젝트, wrapper, Dockerfile을 추가했다.
- Prod Eureka 환경변수는 가이드 예제가 Dev에만 두고 있어 추가하지 않았다. 필요 여부는 확인이 남아 있다.
- 저장소 Secret 이름은 `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `DB_URL_PROD`, `DB_USERNAME_PROD`, `DB_PASSWORD_PROD`와 워크플로가 일치한다. `DOCKER_USERNAME`, `DOCKER_PASSWORD`, `HOST_EC2`, `EC2_KEY`는 가이드상 Organization Secret이라 이 저장소 목록에는 없었다.
- `member-service.mdc`에 실행 이름 `user-service`, 패키지 `com.spark.user`, API 접두사 `/api/v1/members`, `ErrorResponseDto`와 `common.exception`, DTO 접미사, Kafka Secret 제외, Prod Eureka 보류를 반영했다.
- Swagger 껍데기는 저장 없이 기동한다. 로컬 `http://localhost:8080/swagger-ui/index.html`에서 회원, 이메일 인증, 약관, 배송지, 정산 계좌, 프로필 카드, 신고, 멤버십, 관리자 목록을 확인했다. 회원 가입 껍데기는 201이며 응답에 비밀번호가 없다. `./gradlew test`는 통과했다.
- `prod` 프로필에서는 Swagger UI와 API docs를 끈다. 애플리케이션은 아직 DB와 Eureka를 읽지 않는다.

### API 정의서 기준으로 껍데기 재정리

- Swagger 경로를 정의서에 맞췄다. `POST /api/v1/email/verifications`, `POST /api/v1/auth/signup|login|social/signup|social/login|logout|password/reset`, `PATCH /api/v1/auth/password`, `GET|PATCH|DELETE /api/v1/users/{userId}`, `POST|GET /api/v1/users/{userId}/address|account`, `GET /api/v1/terms`, `GET /api/v1/admin/{userId}`.
- 정의서에 없던 신고, 멤버십, 프로필 카드 컨트롤러는 제거했다. 주석으로 남기지 않았다.
- `Member` 엔티티는 `@Table(name = "member")`다. Long PK 필드 `memberId`는 컬럼 `id`에 매핑하고, API `userId`는 `member_uuid`다.
- 로그인 응답에는 JWT를 넣지 않았다. 비밀번호, 인증번호, 계좌번호도 응답 스키마에 없다.
- JPA 의존성은 추가했고, DB 없이 기동되도록 데이터소스와 Hibernate 자동 설정은 빼 두었다. `./gradlew test`는 통과했다. 테스트는 OpenAPI 경로가 정의서와 같은지 확인한다.

### 남은 확인

- 팀 Gateway 예시 경로는 `/api/v1/members/**`다. 현재 컨트롤러는 정의서 경로를 쓴다. Gateway 라우팅을 정의서에 맞출지 확인이 필요하다.
- Prod에 `EUREKA_CLIENT_SERVICEURL_DEFAULTZONE`, `EUREKA_INSTANCE_PREFER_IP_ADDRESS`를 Dev와 같이 넣을지.
- Organization Secret 네 개가 이 저장소에 허용됐는지.
- 공통 성공 본문과 Validation 오류 형식은 아직 정하지 않았다. 잘못된 본문은 현재 Spring 기본 400이다.
- 껍데기 API는 저장하지 않는다. 요청 본문 필드가 정의서 원문과 다르면 원문 기준으로 고친다.
- 커밋과 푸시는 하지 않았다.

## 2026-11-27

- `member` 스키마 기준으로 회원 API 요청·응답을 확정했다. 경로와 HTTP 메서드는 유지하고, 응답은 리소스 본문만 둔다. 공통 성공 래퍼와 시각 문자열 형식은 아직 정하지 않았다.
- 소셜 로그인은 `provider`, `providerUserId`다. 목록 조회(배송지, 계좌, 약관)는 배열이다. 이메일 인증은 발송(201)과 확인(200)을 나누고, 확인 요청에만 인증번호 필드를 둔다. 응답에는 인증번호, 해시, 계좌번호, 암호문, 암호화 키, JWT, Long `id`를 넣지 않는다.
- 가입 요청에 약관 동의 배열을 넣었다. 가입·로그인 응답은 공통 프로필(`userId`, `email`, `nickname`, `profileImageKey`, `preferredLanguage`, `status`, `emailVerifiedAt`)이다. 관리자 회원 조회는 회원 상세이며 `loginId`, `roleCode`는 빼 두었다.
- 컨트롤러와 Request/Response DTO를 위 기준에 맞췄다. `AdminAccountResponseDto`의 식별자 필드가 `userId`로 바뀌어 `AdminAccountService` 빌더 호출 한 줄을 같이 고쳤다. 정의서 CSV는 수정하지 않았다.
- `./gradlew test`는 통과했다. 껍데기는 저장하지 않는다.
- `Deploy-Prod`의 `docker run`만 DB 환경변수를 이름 매핑(`-e SPRING_DATASOURCE_URL` 등)으로 바꿨다. 배포 조건과 `SPRING_PROFILES_ACTIVE`는 그대로다.

## 2026-11-28

- 예외 패키지를 `com.spark.user.common.exception`에서 `com.spark.user.common.error`로 옮겼다. 클래스 내용과 응답 필드는 그대로다.
- 현재 참조만 맞췄다. `member-service.mdc`의 예외 패키지 문장, `common-api.mdc` glob, README 디렉터리 표기. `common/entity`는 공통 베이스 엔티티가 없어 만들지 않았다.
- `./gradlew test`는 통과했다. Java 17, Spring Boot 4.0.10, Gateway 경로 `/api/v1/members/**`와 정의서 경로의 차이는 코드에서 바꾸지 않았다.

## 2026-11-28

- Java 버전 표기를 17로 통일했다. `build.gradle` toolchain, `Dockerfile` Temurin 17, README다. 룰 파일은 수정하지 않았다.
- `./gradlew test`는 통과했다. 컴파일과 테스트가 다시 실행되었다.

## 2026-11-28

- `docs/ReSpark.sql`에서 user-service용 테이블 11개와 `terms_document` 초기 INSERT만 `docs/sql/member-schema.sql`로 추출했다. 외래키 없는 UUID 참조, COMMENT, CHECK, 인덱스는 원본 그대로다.
- `outbox_event`, `processed_event`, 다른 서비스 스키마는 넣지 않았다. 커밋과 푸시는 하지 않았다.

## 2026-11-29

- 로컬 Docker MySQL 8.0 컨테이너 `member-mysql`에 `docs/sql/member-schema.sql`을 적용했다. `member` 테이블 10개, `member_query.profile_card`, `terms_document` 4건을 확인했다. 3306을 쓰던 Windows MySQL84는 중지하고 시작 유형을 수동으로 바꿨다. 데이터 파일은 지우지 않았다.
- 레포에 Config 서버 클라이언트와 `docs/backend-config` 소스는 없다. 기본 `standalone`은 DB 자동 설정을 끄고, `local`은 `dev`와 같이 로컬 MySQL과 `ddl-auto: validate`를 쓴다. DB 비밀번호는 `DB_PASSWORD`로만 받는다. `prod`는 기존처럼 데이터소스를 켜지 않는다.
- `Member.memberId`는 `member.id`, API `userId`는 `member_uuid`다. `MemberRepository.findByMemberUuid`를 추가했다. 껍데기 서비스는 아직 저장하지 않는다.
- `./gradlew test` 1건 통과. `local`/`dev` 기동에서 MySQL 8.0.46 연결과 JPA validate가 통과했다. 확인용 앱은 종료했다. 커밋과 푸시는 하지 않았다.

## 2026-11-29

- `member-service.mdc` glob을 메인 Java, 테스트 Java, 리소스 yml로 좁혔다. 없는 `docs/backend-config` 참조를 빼고, 스키마 추출본은 `docs/sql/member-schema.sql`, 예외 필드는 `ErrorResponseDto`의 `timestamp`, `status`, `code`, `message`로 맞췄다.
- `BaseEntity`에 `created_at`, `updated_at`만 두고 `Member`가 상속한다. 시각은 MySQL DEFAULT와 ON UPDATE가 채우므로 `@EnableJpaAuditing`은 넣지 않았다. `created_at`만 있는 테이블은 상속 대상이 아니다.
- `./gradlew test` 통과. `standalone`은 DB 없이 기동하고, `local`은 MySQL 8.0.46에서 JPA validate가 통과했다. 확인용 앱은 종료했다. 커밋과 푸시는 하지 않았다.

## 2026-11-29

- 이슈 [#4](https://github.com/Spharos8th-SparkTeam/backend-user/issues/4), 브랜치 `feature/4-emailSignUp`. `GET /api/v1/terms`는 시행 중인 약관을 조회한다. `POST /api/v1/auth/signup`은 필수 약관 동의 후 회원, 비밀번호 해시, 약관 동의를 한 트랜잭션으로 저장하고 이메일·닉네임 중복을 거절한다.
- 가입 요청과 인증 확인 응답에는 증표 필드가 없다. 필드를 추가하지 않고, 같은 이메일의 최신 `SIGNUP` 챌린지가 확인되었고 만료 전이며 아직 회원에 연결되지 않았을 때만 가입을 허용한다. 이 서버 측 연결을 유지할지, 확인 응답의 일회용 증표를 가입 요청에 받을지는 결정이 필요하다.
- 메일 호스트, 포트, 발신 주소, 인증 정보가 없다. 설정이 없으면 발송은 실패하고 챌린지는 롤백된다. 인증번호 유효 시간은 명세에 없어 임시 10분이다. 409 코드 대역이 없어 중복 이메일 4009, 중복 닉네임 4010을 임시로 썼다.
- `./gradlew test` 11건 통과. DB는 사용하지 않는다. `./gradlew localMysqlTest` 8건은 로컬 `member-mysql`에서 약관 4건, 가입 저장, 필수 약관 누락, 미인증·만료·사용됨, 중복, 동의 저장 실패 롤백, 발송 실패 롤백을 통과했다. 테스트 행은 지웠다. 커밋과 푸시는 하지 않았다.

## 2026-11-29

- 이슈 #4, 브랜치 `feature/4-emailSignUp`을 유지했다. 새 이슈와 브랜치는 만들지 않았다. 프로토타입 `https://spark-market-two.vercel.app/signup`을 열었다.
- 화면은 약관 동의(필수: 서비스 이용약관, 개인정보, 만 14세 / 선택: 마케팅), 인증번호 발송·확인, 확인 전 같은 버튼으로 다시 발송, 확인 후 이메일을 바꾸면 인증이 풀림, 완료 후 홈 `/`과 자동 닉네임 로그인이다. 재발송 전용 버튼과 대기 시간은 없었다. 데모 인증번호는 4자리다.
- CSV·Swagger·코드는 `POST /api/v1/email/verifications`(발송 201, 확인 200), `POST /api/v1/auth/signup`(201), `GET /api/v1/terms`다. 가입 본문은 이메일, 닉네임, 비밀번호, 언어, 약관 동의이고 인증 증표가 없다. 서버 약관은 SERVICE, PRIVACY, PAYMENT가 필수이고 MARKETING이 선택이다. 인증번호는 6자리만 받는다.
- 최종 가입은 그 이메일의 최신 `SIGNUP` 챌린지가 확인되었고, 만료 전이며, 아직 회원에 연결되지 않았으면 허용한다. 요청자가 증표를 가졌는지는 보지 않는다. 공개 DTO와 SQL은 바꾸지 않았다.
- 확인 성공 시 일회용 `verificationToken`을 반환하고 가입 요청에 실어 보내는 안은 응답에 정리했다. `email_challenge`의 `code_hash`를 확인 시점에 토큰 해시로 바꾸고, `member_uuid` 연결은 가입 트랜잭션 안에서만 하면 컬럼 추가 없이 가능하다. 가입이 롤백되면 `member_uuid`는 비어 같은 토큰으로 다시 시도할 수 있다.
- 변경 파일: `EmailSignupLocalMysqlTest`, `EmailVerificationService`(주석), `docs/ai-log.md`.
- 기존 테스트: `./gradlew test` 11건 통과. DB를 쓰지 않는다. `localMysqlTest`의 기존 8건 필터는 통과했고, 약관 조회·가입 저장·동의 저장 실패 롤백 3건을 다시 실행해 3건 통과를 확인했다. 발송·확인은 `EmailSender`를 테스트 더블로 바꿔 실제 SMTP 없이 검증된다. 별도 테스트 구현 클래스는 없다.
- 새 회귀 `rejectsConfirmedEmailWhenSignupRequestHasNoProof`: 확인된 이메일로 증표 없이 가입하면 400/4004를 기대한다. 결과는 201이라 실패했다. 회원 행은 테스트 종료 시 지운다.
- 프론트 합의: 확인 응답과 가입 요청의 `verificationToken`, CSV·Swagger 반영, 증표 없음의 내부 코드(현재 후보는 4004), `code_hash` 재사용과 전용 컬럼 중 선택. 함께 볼 차이: 닉네임 자동 생성, 만 14세와 안전결제 약관, 인증번호 자릿수, 비밀번호 규칙, 가입 화면의 언어, 가입 후 홈 이동.
- 남은 작업: 실제 SMTP 미검증, 인증번호 유효 시간 임시 10분, 409 내부 코드 대역(4009·4010). 커밋·푸시·PR은 하지 않았다.

## 2026-11-29

- 이슈 #4, 브랜치 `feature/4-emailSignUp`. 기존 미커밋 변경은 유지했다. `POST /api/v1/email/verifications`의 SIGNUP 확인 성공 200만 일회용 `verificationToken`을 반환한다. 발송 201에는 없다.
- `POST /api/v1/auth/signup`은 증표를 받아 그 이메일의 최신 `SIGNUP` 챌린지만 본다. 이메일, 용도, 만료, 미사용, 증표 일치를 확인하고, 증표가 없으면 400/4004로 거절하며 회원을 저장하지 않는다. 다른 이메일 증표, 재발송 뒤 이전 증표, 확인 전 인증번호도 4004다.
- SQL은 바꾸지 않았다. `email_challenge.code_hash`는 확인 전 인증번호 해시, SIGNUP 확인 후 증표 해시다. 증표 원문은 DB와 로그에 남기지 않는다. 증표 소비는 `member_uuid` 연결이고 가입 저장과 같은 트랜잭션이다. 최신 행을 잠가 동시 가입은 하나만 성공한다. 가입이 롤백되면 연결도 롤백되어 만료 전 같은 증표로 다시 시도할 수 있다.
- 약관은 `docs/sql/member-schema.sql` 그대로다. `GET /api/v1/terms`는 `contentUrl`을 반환한다. 만 14세 항목과 안전결제 약관 차이는 프론트 확인 사항이다. 요청·응답 예시는 `docs/email-signup-api-examples.md`에 두었다. `docs/api-specification-fixed.csv`는 수정하지 않았고 확정 표시도 하지 않았다.
- 발송 횟수와 인증번호 실패 횟수 제한은 없다. 발송 제한은 같은 이메일·용도의 최근 `email_challenge` 건수를 저장 전에 세면 컬럼 추가 없이 가능하다. 횟수, 간격, 429 코드는 정해지지 않았다. 확인 실패 횟수는 남길 컬럼이 없고, 이 서비스에 Redis도 없어 현재 구조만으로는 막을 수 없다.
- 변경 파일: `EmailVerificationService`, `EmailVerificationController`, `EmailVerificationResponseDto`, `EmailChallenge`, `EmailChallengeRepository`, `AuthService`, `AuthController`, `AuthSignupRequestDto`, `SwaggerConfig`, `EmailVerificationServiceTest`, `AuthServiceSignupTest`, `EmailSignupLocalMysqlTest`, `UserServiceApplicationTests`, `README.md`, `docs/email-signup-api-examples.md`, `docs/ai-log.md`.
- `./gradlew test` 13건 통과. DB는 사용하지 않는다. `./gradlew localMysqlTest` 13건은 로컬 `member-mysql`에서 통과했다. 정상 가입, 증표 없음, 다른 이메일 증표, 만료, 재사용, 재발송 뒤 이전 증표, 동시 가입, 저장 롤백 후 재시도, 약관 `contentUrl`을 확인했다. 발송·확인은 `EmailSender` 테스트 더블이다. 테스트 행은 지웠다.
- 따로 남은 확인: 실제 SMTP 미검증, 인증번호 유효 시간 임시 10분, 409 내부 코드 대역(4009·4010). 커밋·푸시·PR은 하지 않았다.

## 2026-11-29

- 이슈 #4, 브랜치 `feature/4-emailSignUp`. 기존 미커밋 변경은 유지했다. 새 이슈와 브랜치는 만들지 않았다. `verificationToken` 발급·검증·소비, 가입 트랜잭션, 약관 `contentUrl`은 그대로다.
- 팀 공통 설정과 이 레포에는 요청 제한 필터, Bucket4j, Resilience4j, Redis 클라이언트가 없다. Redis는 기술 스택 목록에만 있다. `email_challenge`에는 실패 횟수 컬럼이 없어, 건수만 읽고 따로 저장하면 동시 요청이 한도를 넘기고 재발송이 실패 횟수를 지운다.
- SIGNUP만 `email_verification_limit` 행을 `INSERT IGNORE`한 뒤 `FOR UPDATE`로 잠그고, 그 다음 발송 건수를 센다. 확인 거절은 `BusinessException`에서 커밋해 실패 횟수가 남는다. 발송 실패는 챌린지와 그때 만든 한도 행을 롤백한다. 재발송은 횟수를 지우지 않는다. 잠금 시각이 지나거나 확인이 성공하면 횟수를 비운다.
- 임시값이다. 재발송 간격 60초, 시간당 5회, 실패 5회, 잠금 15분. README에 임시값이라고 적었다. `429`는 `9000` 재발송 간격, `9001` 시간당 발송, `9002` 인증 시도. 5번째 실패부터 9002이고, 잠금 중에는 올바른 번호도 거절한다. 409 임시 코드 4009·4010은 바꾸지 않았다.
- SQL은 `docs/sql/email-verification-limit.sql`이다. `docs/ReSpark.sql`과 공유 CSV는 수정하지 않았다. 새 로컬 DB는 `docs/sql/member-schema.sql` 다음, 이미 스키마가 있는 로컬 DB는 이 파일만 적용한다. 로컬 `member-mysql`에만 적용했다. 공유 Dev·Prod에는 실행하지 않았다.
- 변경 파일: `EmailVerificationLimit`, `EmailVerificationLimitRepository`, `EmailVerificationLimitProperties`, `EmailVerificationService`, `EmailChallengeRepository`, `EmailVerificationController`, `ErrorCode`, `application.yml`, `docs/sql/email-verification-limit.sql`, `README.md`, `docs/email-signup-api-examples.md`, `EmailVerificationServiceTest`, `EmailSignupLocalMysqlTest`, `docs/ai-log.md`.
- `./gradlew test` 16건 통과. DB를 쓰지 않고 `EmailSender`는 목이다. `./gradlew localMysqlTest` 21건은 로컬 `member-mysql`에서 통과했다. 한도 초과, 거절 뒤 실패 횟수 유지, 재발송 뒤 횟수 유지, 동시 발송, 잠금 해제 후 증표 가입, 기존 가입 흐름을 확인했다. 간격과 잠금은 시각을 앞당겨 검증했다. 발송은 `EmailSender` 테스트 더블이다. 실제 SMTP는 검증하지 않았다. 테스트 행은 지웠다.
- 따로 남은 확인: 실제 SMTP, 인증번호 유효 시간 임시 10분, 409 내부 코드 대역(4009·4010), 한도 테이블의 공유 스키마 합의. 커밋·푸시·PR은 하지 않았다.

## 2026-11-29

- 이슈 #4, 브랜치 `feature/4-emailSignUp`. `verificationToken`, 가입 트랜잭션, 요청 제한, 약관 `contentUrl`은 유지했다. 새 이슈와 브랜치는 만들지 않았다.
- 10분 코드는 15분 잠금 해제 시점보다 먼저 만료된다. `expiredCodeAtLockReleaseRequiresNewCodeBeforeSignup`에서 기존 번호는 `400`/`4005`이고, 잠금 해제 후 새 번호 발송 `201` → 확인 `200` → 가입 `201`을 확인했다.
- `EmailSender` 구현체는 `UnconfiguredEmailSender`뿐이다. SMTP 구현이 없다. 기록은 SMTP 구현 및 설정 필요. 발송 검증은 테스트 더블이다.
- `docs/email-signup-api-examples.md`에 프론트가 보낼 `verificationToken`, 잠금 해제 후 새 번호, 임시 제한값, 409 임시 코드 `4009`·`4010`, SMTP 미구현을 적었다. 공유 CSV는 수정하지 않았다.
- 로컬 `.github/workflows/gradle.yml`의 `Deploy-Dev`는 주석이다. `develop` 머지만으로 Dev 자동 배포되지 않는다. `prod` 데이터소스는 꺼져 있다. Config Client는 없다. 워크플로, 다른 레포, 공유 DB는 수정하지 않았다.
- `./gradlew test` 16건 통과. DB를 쓰지 않는다. `./gradlew localMysqlTest` 22건은 로컬 `member-mysql`에서 통과했다. 테스트 행은 지웠다.

## 2026-11-29

- 이슈 #4, 브랜치 `feature/4-emailSignUp`, Draft PR #5. 커밋·푸시·머지는 하지 않았다. `verificationToken`, 가입 트랜잭션, 요청 제한, 약관 `contentUrl`은 유지했다.
- UTF-8 72바이트를 넘는 가입 비밀번호는 BCrypt 해시 전에 `400`/`4011`로 거절한다. ASCII 73자, 한글 25자(75바이트)를 확인했다. 72바이트는 통과한다. 10~20자·문자 조합 규칙은 넣지 않았다.
- 가입 `agreements`는 `@NotEmpty`와 `List<@NotNull @Valid TermsAgreementRequestDto>`다. `agreements: [null]`은 HTTP 400이고 회원을 저장하지 않는다.
- 공개 이메일 인증은 SIGNUP만 처리한다. `PASSWORD_RESET`, `PASSWORD_CHANGE`, `WITHDRAW`는 발송·확인 전에 `400`/`4012`이고 `EmailSender`를 호출하지 않는다.
- `MAIL_HOST`가 있으면 `SmtpEmailSender`, 없으면 `UnconfiguredEmailSender`다. 인증번호는 로그에 남기지 않는다.
- `./gradlew test` 17건 통과. DB와 SMTP를 쓰지 않는다. `./gradlew localMysqlTest` 24건은 로컬 `member-mysql`에서 통과했다. 발송은 테스트 더블이다. `./gradlew localSmtpTest` 1건은 GreenMail 수신함에서 발송, 수신, 확인 200, 가입 201을 통과했다. 테스트 행은 지웠다.
- 남은 Dev 설정: `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`, `MAIL_SMTP_STARTTLS`. 로컬 수신함은 인증 없는 SMTP와 STARTTLS 끄기였다. Dev 실발송은 검증하지 않았다. backend-config의 user-service 설정과 Config Client는 아직 없다.

## 2026-11-29

- 이슈 #4, 브랜치 `feature/4-emailSignUp`, Draft PR #5. DTO 리뷰 2건과 `.cursor/rules/member-service.mdc`만 반영했다. 커밋·푸시는 하지 않았다.
- 가입 `agreements`는 `@NotEmpty`, `@Valid`, `List<@NotNull TermsAgreementRequestDto>`다. `POST /api/v1/auth/signup`의 `agreements: [null]`과 원소 내부 `termsId`·`agreed` null은 400이고 `AuthService.signup`은 호출되지 않는다. 유효한 약관 원소는 가입 서비스까지 전달된다.
- `AddressCreateRequestDto`, `AuthPasswordUpdateRequestDto`의 클래스 수준 `@Setter`는 코드에서 호출되지 않았다. Jackson 3 기본은 public setter와 public 필드만 보고, 두 클래스는 기본 생성자라 setter가 요청 바인딩에 쓰이고 있었다. setter와 import를 제거했고, 기존 `@AllArgsConstructor`에 `@JsonCreator`만 붙였다. 다른 DTO는 바꾸지 않았다.
- 배송지 JSON은 기존 필드명과 값으로 201 응답에 바인딩되고, `recipientName` 누락은 400이다. 비밀번호 변경은 `currentPassword`, `password`가 바인딩되고 응답 직렬화에는 없으며, `password` 누락은 400이다.
- `./gradlew test` 23건 통과. DB를 쓰지 않는다. `localMysqlTest`의 `rejectsNullAgreementElementWithoutSavingMember` 1건은 로컬 `member-mysql`에서 400과 회원 미저장을 통과했다.

## 2026-11-29

- 이슈 #4, 브랜치 `feature/4-emailSignUp`, Draft PR #5. BCrypt 한도 주석만 고쳤다. 72바이트를 넘으면 해싱 전에 요청 오류로 처리한다고 적었다.
- `./gradlew test` 23건 통과. DB를 쓰지 않는다. `./gradlew localMysqlTest` 24건과 `./gradlew localSmtpTest` 1건은 로컬 `member-mysql`에서 통과했다. SMTP 검증은 GreenMail 수신·가입이다. Dev SMTP 실발송은 하지 않았다.

## 2026-11-29


- 이슈 [#6](https://github.com/Spharos8th-SparkTeam/backend-user/issues/6), 브랜치 `feature/6-emailLogIn`. PR #5는 아직 OPEN이라 `develop`이 아니라 `feature/4-emailSignUp`의 `2a043d6` 위에 만들었다. 로그인 변경은 #5에 넣지 않았다.
- 가입은 `MemberCredential.create`와 `OneWayHasher.hash`로 `password_hash`를 저장한다. 로그인은 `MemberRepository.findByEmail`과 자격 증명 조회로 그 해시를 `OneWayHasher.matches`에 넘긴다.
- 없는 회원, 틀린 비밀번호, 자격 증명 행이 없는 회원은 `401`/`4100`이다. 자격 증명이 없어도 해시 비교는 한 번 호출한다. `member_social_account`는 보지 않는다. 비밀번호가 맞은 뒤 `SUSPENDED`는 `401`/`4101`, `WITHDRAWN`는 `401`/`4102`다. 정지 회원도 비밀번호가 틀리면 `4100`이다. `suspended_until`이 과거여도 `status`가 `SUSPENDED`이면 거절한다. 403 코드 대역이 없어 401 범위를 썼다.
- 기존 `POST /api/v1/auth/login`은 비밀번호를 보지 않고 임의 `userId`, 요청 이메일, `ACTIVE`로 200을 반환했다. 지금은 `authenticateEmailLogin`이 끝난 직후가 토큰 발급 연결 지점이다. 그 자리에서 `UserResponseDto`를 만들지 않고 `IllegalStateException`을 던진다. 서명, 쿠키, Bearer, 갱신, 로그아웃은 정하지 않았다. 이 예외를 로그인 계약으로 두지 않는다.
- 변경 파일: `AuthService`, `AuthController`, `ErrorCode`, `Member`, `MemberRepository`, `AuthServiceLoginTest`, `EmailLoginLocalMysqlTest`, `README.md`, `docs/ai-log.md`.
- `./gradlew test` 28건 통과. DB를 쓰지 않는다. `./gradlew localMysqlTest --tests com.spark.user.auth.EmailLoginLocalMysqlTest` 5건은 로컬 `member-mysql`에서 통과했다. 가입으로 저장한 해시, 틀린 비밀번호, 없는 회원, 정지·탈퇴, 자격 증명 없음, 성공 프로필을 반환하지 않음을 확인했다. 테스트 행은 지웠다. 커밋·푸시·PR은 하지 않았다.

## 2026-11-30

- 이슈 #6, 브랜치 `feature/6-emailLogIn`. 비밀번호·회원 상태 검증은 그대로 두고, 발급기가 있을 때만 그 다음에 회원 UUID 토큰을 만든다. 응답 본문은 기존 `UserResponseDto`이고 토큰은 넣지 않는다. 발급기나 전달이 없으면 성공 프로필을 반환하지 않는다.
- 서명 알고리즘, 쿠키, Bearer는 팀 합의가 없다. 테스트에서만 HMAC으로 발급·검증하고, 그 키와 전달 헤더는 `application-dev.yml`, `application-prod.yml`, `.env.example`, 공유 CSV에 넣지 않았다. 재발급과 로그아웃은 건드리지 않았다.
- `GET /api/v1/users/{userId}`는 검증된 회원 UUID와 경로가 같을 때만 저장 프로필을 반환한다. 토큰 없음 `401`/`4103`, 만료 `401`/`4104`, 서명 불일치 `401`/`4105`다. 다른 회원은 `403`이다. 403 코드 대역이 없어 임시 `4300`을 썼다. 404 대역도 없어 원장이 없으면 번호 없는 서버 오류다.
- 변경 파일: `AuthService`, `AuthController`, `IssuedLogin`, `LoginAccessToken`, `CurrentMember`, `UserService`, `UserController`, `ErrorCode`, 로그인·본인 조회 테스트와 테스트 전용 토큰 설정, `README.md`, `docs/ai-log.md`.
- 작업 전 `./gradlew test` 28건 통과. 작업 후 `./gradlew test` 38건 통과. DB를 쓰지 않는다. 없는 회원, 틀린 비밀번호, 정지·탈퇴, 자격 증명 없음 테스트는 유지했다. 로컬 MySQL과 `DB_PASSWORD`가 없어 `localMysqlTest` 7건은 건너뛰었다. 저장된 해시로 로그인하는 테스트는 실행하지 못했다. 커밋·푸시·PR은 하지 않았다.

## 2026-11-30

- 이슈 #6, 브랜치 `feature/6-emailLogIn`. 기존 미커밋 로그인 변경은 유지했다. 가입 worktree와 Draft PR #5는 수정하지 않았다. 새 이슈와 브랜치는 만들지 않았다.
- 팀 저장소에 확정 JWT 설정이 없어 로컬 검증은 RS256이다. `authenticateEmailLogin`이 통과한 뒤에만 JWT를 발급하고 `sub`는 회원 UUID다. 서명 키, 발급자, 대상, 유효 시간은 `JWT_PRIVATE_KEY`, `JWT_PUBLIC_KEY`, `JWT_ISSUER`, `JWT_AUDIENCE`, `JWT_ACCESS_TOKEN_TTL`이다. 개인키는 회원 서비스 발급에만 쓰고, 검증은 공개키로 한다. 실제 앱은 Spring Security가 서명, 만료, 발급자, 대상을 검증한다. 토큰 원문과 키는 로그에 남기지 않는다.
- 쿠키와 응답 헤더 전달은 미정이라 발급과 전달을 나눴다. 전달 헤더 이름은 Dev/Prod 기본값, `.env.example`, 공유 CSV에 넣지 않았다. 로컬 테스트만 임시 헤더로 토큰을 읽어 `Authorization: Bearer`로 본인 조회를 검증한다. 발급 설정이나 전달 설정이 없으면 로그인 성공 프로필을 반환하지 않는다.
- `GET /api/v1/terms`, `POST /api/v1/email/verifications`, `POST /api/v1/auth/signup`, `POST /api/v1/auth/login`은 토큰 없이 열린다. 주소, 계좌, 관리자, 비밀번호 변경, 소셜, 회원 수정·탈퇴는 이번 설정에서 막지 않았다. `GET /api/v1/users/{userId}`만 토큰을 요구한다.
- 가입 성공 직후 같은 `issue`와 `deliver`를 재사용할 위치는 `AuthService.signup` 반환 직전이다. 자동 로그인, 로그아웃, 재발급은 연결하지 않았다. DB에 없는 본인 UUID의 응답 번호는 정하지 않아 번호 없는 서버 오류로 두었다.
- 변경 파일: `Rs256LoginAccessToken`, `RsaPem`, `LoginJwtConfig`, `LoginJwtConditions`, `LoginSecurityConfig`, `LoginAuthenticationEntryPoint`, `CurrentMember`, `LoginAccessToken`, `AuthService`, `AuthController`, `UserController`, 로그인 접근 테스트, `README.md`, `.env.example`, `docs/email-login-access.md`, `docs/ai-log.md`. 테스트용 HMAC 필터는 삭제했다.
- `./gradlew test` 39건 통과, 실패 0, 건너뜀 0. DB와 공유 Secret을 쓰지 않는다. 정상 로그인 후 Bearer 본인 조회 200, 토큰 없음 `401`/`4103`, 만료 `401`/`4104`, 잘못된 서명 `401`/`4105`, 타인 조회 `403`을 확인했다. 전달 설정이 없으면 성공 프로필을 반환하지 않는다. 약관·가입 경로는 토큰 없이 통과한다.
- `./gradlew localMysqlTest` 31건 통과, 실패 0, 건너뜀 0. 로컬 `member-mysql`만 사용했다. 저장된 해시로 로그인 200 뒤 Bearer 본인 조회 200, 만료·서명 오류 401, 타인 403, 틀린 비밀번호·정지·탈퇴는 토큰 없이 401이다. 테스트 행은 지웠다. 회원·챌린지·한도 행은 0건이다.
- 미검증: Dev·Prod JWT 키 실주입, Gateway 실제 연동, 쿠키 전달, 로그아웃, 재발급, 가입 후 자동 로그인. 커밋·푸시·PR은 하지 않았다.

## 2026-11-30

- 이슈 #6, 브랜치 `feature/6-emailLogIn`. 미커밋 RS256 발급·검증은 유지했다. 가입 worktree와 PR #5는 수정하지 않았다. 공유 명세에 토큰 전달 방식이 없어, 이 브랜치의 1차 연동은 로그인 200의 `Authorization: Bearer <accessToken>`이다. 응답 본문은 기존 프로필이다. 테스트 전용 헤더 `X-Test-Access-Token`은 뺐다.
- 프론트는 그 헤더 값 전체를 다음 요청의 `Authorization`에 그대로 보낸다. 다른 출처에서 응답 헤더를 읽으려면 Gateway가 `Access-Control-Expose-Headers: Authorization`을 붙여야 한다. 이 서비스는 CORS 헤더를 만들지 않는다. 계약은 `docs/email-login-access.md`다.
- 가입 저장이 끝난 뒤 자동 로그인을 붙일 위치는 `AuthService.signup`의 `issue`와 `AuthController.signup`의 `deliver`다. 새로고침 복원, 갱신, 로그아웃, 자동 로그인은 연결하지 않았다.
- `./gradlew test` 39건 통과, 실패 0, 건너뜀 0. DB와 공유 Secret을 쓰지 않는다. 로그인 200의 `Authorization` 값으로 본인 조회 200, 없음 `401`/`4103`, 만료 `401`/`4104`, 잘못된 서명 `401`/`4105`, 타인 `403`을 확인했다.
- `./gradlew localMysqlTest` 31건 통과, 실패 0, 건너뜀 0. 로컬 `member-mysql`만 사용했다. 저장 해시로 로그인 200 뒤 같은 헤더로 본인 조회 200이다. 틀린 비밀번호·정지·탈퇴는 토큰 없이 401이다. 이번 테스트 행은 지웠다.
- 실제 HTTP는 포트 8096의 로컬 앱이다. 가입 worktree의 8080·8081은 건드리지 않았다. 로컬 Mailpit로 가입한 테스트 계정으로 로그인 200, 그 `Authorization`으로 본인 조회 200을 확인했다. 없음 4103, 만료 4104, 잘못된 서명 4105, 타인 403이다. 틀린 비밀번호 4100, 정지 4101, 탈퇴 4102에는 `Authorization`이 없다. 약관 200, 인증·가입·로그인 빈 본문은 400이라 보안 설정에 막히지 않았다. 앱 로그에 키·토큰·인증번호는 없다. 테스트 계정 행은 지웠다. 기존 회원 3건은 그대로다.
- 아직 공개인 API는 오늘 완료로 보지 않는다. 토큰 없이 `PATCH /api/v1/users/{userId}` 200, `DELETE` 204, 주소·계좌·관리자 조회 200, 로그아웃 204, 비밀번호 변경·재설정·소셜 로그인 빈 본문 400이다.
- 미검증: Dev·Prod 키 실주입, Gateway CORS와 검증 실연동, 갱신, 로그아웃, 가입 후 자동 로그인. 커밋·푸시·PR은 하지 않았다.

## 2026-11-30

- 이슈 #6, 브랜치 `feature/6-emailLogIn`. 기존 RS256 발급과 `Authorization: Bearer` 전달은 유지했다. 가입 PR #5와 다른 저장소는 수정하지 않았다. 로그아웃, 갱신, 가입 후 자동 로그인은 이번 접근 제어에 넣지 않았다.
- 토큰 없이 열리는 경로는 `GET /api/v1/terms`, `POST /api/v1/email/verifications`, `POST /api/v1/auth/signup`, `POST /api/v1/auth/login`이다. `/api/v1/auth/**` 전체는 열지 않는다. 회원 수정·탈퇴, 배송지, 정산 계좌는 인증과 본인 UUID가 필요하다. 관리자 조회는 권한 계약이 없어 열지 않고, 토큰의 역할 값은 보지 않는다. 403 대역이 없어 관리자 거절은 임시 `4301`이다. 공유 명세에는 넣지 않았다.
- 수정·탈퇴·배송지·정산 계좌·소셜·비밀번호 변경·재설정은 아직 저장하지 않는다. 인증과 소유 확인을 통과하면 기존 뼈대 응답이다. 비밀번호 재설정은 증표가 생기기 전에는 공개하지 않는다. 로그인 토큰이 있어도 비밀번호는 바꾸지 않는다.
- `./gradlew test` 41건 통과, 실패 0, 건너뜀 0. DB와 공유 Secret을 쓰지 않는다. `./gradlew localMysqlTest` 32건 통과, 실패 0, 건너뜀 0. 로컬 `member-mysql`만 사용했다.
- 실제 HTTP는 포트 8096이다. 가입 worktree의 8080·8081은 그대로다. 약관 200, 인증·가입·로그인 빈 본문 400, 가입 201, 로그인 200의 `Authorization`으로 본인 조회 200이다. 토큰 없이 수정·탈퇴·주소·계좌·관리자·비밀번호 변경·재설정·소셜 로그인은 `401`/`4103`이다. 타인 수정·주소·계좌는 `403`/`4300`, 일반 회원 관리자 조회는 `403`/`4301`이다. 본인 수정 200 뒤 저장 닉네임은 그대로고, 본인 탈퇴 204 뒤 상태는 `ACTIVE`다. 재설정 비밀번호로는 로그인 `401`/`4100`이고 기존 비밀번호 로그인은 200이다. 로그아웃은 이번 범위 밖이라 토큰 없이 204다. 앱 로그에 키·토큰·비밀번호는 없다. 이번 테스트 행은 지웠다. 회원 3건, 챌린지 6건, 한도 4건은 시작과 같다.
- 미검증: Dev·Prod 키 실주입, Gateway CORS와 검증 실연동, 갱신, 로그아웃 구현, 가입 후 자동 로그인. 커밋·푸시·PR은 하지 않았다.

## 2026-11-30

- 이슈 #6, 브랜치 `feature/6-emailLogIn`. 가입 worktree와 PR #5는 수정하지 않았다. `bin/`, `.env`, 실제 키와 토큰은 넣지 않았다. README와 `docs/email-login-access.md`의 403 설명을 임시 `4300`/`4301`에 맞췄다.
- 위 기록의 `test` 41건, `localMysqlTest` 32건, 포트 8096 HTTP는 이전 결과다. 이번 실행은 기존 `member-mysql`에서 `./gradlew test localMysqlTest --rerun-tasks`다. `test` 41건 통과, 실패 0, 건너뜀 0. `localMysqlTest` 32건 통과, 실패 0, 건너뜀 0. 로그인 200의 Bearer로 본인 조회 200, 미인증 `401`/`4103`, 타인 `403`/`4300`, 약관 `200`, 가입 빈 본문 `400`을 포함한다.
- 그 다음 JWT 설정이 없는 `EmailLoginNotConnectedTest`에 가입 공개 경로 확인을 추가하고 그 클래스만 실행했다. 3건 통과, 실패 0. 보호 경로와 비밀번호 재설정은 `401`/`4103`이고, 발급 설정이 없으면 로그인 성공 프로필을 반환하지 않는다. 인증 발송·가입·로그인 빈 본문은 `400`이다.
- 공통 파일은 가입 브랜치와 합치지 않았다. #5는 아직 머지 전이다.

## 2026-11-30

- 이슈 #6, 브랜치 `feature/6-emailLogIn`. 가입 worktree와 PR #5는 수정하지 않았다. 자동 로그인, 갱신, 로그아웃은 추가하지 않았다. RS256 발급과 로그인 200의 Bearer 본인 조회는 유지했다.
- JWT 검증 설정이 없으면 보호 필터 체인이 빠지고 `permitAll`로 내려갔다. 보호 경로는 설정이 없어도 그 필터에서 `401`/`4103`이다. 약관 조회, 가입용 이메일 인증, 가입, 로그인은 공개다.
- 이번 실행은 `EmailLoginNotConnectedTest` 3건, `EmailLoginAccessTest` 4건이다. 실패 0, 건너뜀 0. 설정 누락 시 회원 조회는 서비스에 들어가지 않는다. 정상 JWT의 본인 조회 200과 타인 403은 `EmailLoginAccessTest`다. 전체 `./gradlew test`와 실메일은 이번 실행에 없다.
- #5는 머지 전이라 develop 대상 PR은 열지 않았다.

- 이슈 #4, 브랜치 `feature/4-emailSignUp`, Draft PR #5. SMTP 리뷰를 반영했다. `feature/6-emailLogIn`은 작업 트리가 깨끗해서 변경 없이 이 브랜치로 전환했다.
- `MAIL_USERNAME`이 있으면 `MAIL_PASSWORD`와 `MAIL_SMTP_STARTTLS=true`가 필수다. STARTTLS가 없거나 `false`이거나 `true`가 아니면 기동 오류를 낸다. 오류에는 설정 이름 `MAIL_SMTP_STARTTLS`만 담고, 입력값과 계정, 비밀번호는 메시지와 로그에 넣지 않는다.
- STARTTLS를 쓰면 `mail.smtp.starttls.enable`과 `mail.smtp.starttls.required`를 모두 `true`로 둔다. 계정이 있으면 `mail.smtp.auth`도 `true`다. `MAIL_HOST`가 없으면 기존처럼 `UnconfiguredEmailSender`다.
- `.env.example`과 README에 계정을 쓰는 Dev SMTP는 `MAIL_SMTP_STARTTLS=true`가 필수라고 적었다.
- `./gradlew test` 30건 통과, 실패 0, 건너뜀 0. DB와 외부 SMTP를 쓰지 않는다. 계정이 있고 STARTTLS를 생략하거나 `false`, `yes`이면 설정이 실패한다. 계정과 `STARTTLS=true`이면 AUTH와 STARTTLS 필수 설정이 적용된다.
- `./gradlew localSmtpTest` 1건 통과, 실패 0, 건너뜀 0. 로컬 GreenMail 검증이다. `member-mysql`과 인증 없는 수신함에서 발송, 수신, 확인 200, 가입 201을 통과했다. 계정은 비우고 STARTTLS는 껐다.
- Dev 인증·TLS 실발송은 하지 않았다. Dev SMTP 호스트, 계정, Config Client 연결은 아직 없다.

## 2026-11-30

- 이슈 #4, Draft PR #5, 기존 브랜치 `feature/4-emailSignUp`. `feature/6-emailLogIn`에 미커밋 변경이 있어 그 작업 트리는 그대로 두고 별도 worktree에서 진행했다. 새 이슈와 브랜치는 만들지 않았다.
- `POST /api/v1/auth/signup` 요청에서 `nickname`을 뺐다. 서버가 12자의 영문 소문자·숫자 닉네임을 만들어 저장하고, 응답과 DB에 같은 값을 남긴다. 길이 상한 30과 `uk_member_nickname`은 유지한다. 충돌하면 그 트랜잭션을 롤백한 뒤 새 트랜잭션에서 최대 5번 다른 후보를 저장한다. 중복 이메일은 기존 `409`/`4009`이고 닉네임 재시도를 하지 않는다.
- 신규 이메일 가입 비밀번호는 10~20자, 숫자·영문 대문자·영문 소문자·특수문자(`! ~ - * ^`) 중 3종류 이상이다. 맞지 않으면 해시 전에 `400`/`4013`이다. UTF-8 72바이트 초과는 해시 전에 `400`/`4011`이다. 로그인, 비밀번호 변경, 재설정에는 적용하지 않았다.
- 발송 `201`에는 `verificationToken`이 없고, 확인 `200`의 값을 가입 요청에 넣는다. 가입 후 자동 로그인과 메인(`/`) 이동은 이슈 #6 인증 발급의 후속이다. 약관 HTML 게시는 미루고 `contentUrl`과 필수 약관 검증은 유지했다.
- 변경 파일: `AuthSignupRequestDto`, `AuthService`, `SignupNicknameGenerator`, `AuthController`, `ErrorCode`, `SwaggerConfig`, `AuthServiceSignupTest`, `RequestDtoBindingTest`, `EmailSignupLocalMysqlTest`, `EmailSignupSmtpTest`, `docs/api-specification-fixed.csv`, `docs/email-signup-api-examples.md`, `README.md`, `docs/ai-log.md`.
- `./gradlew test` 38건 통과, 실패 0, 건너뜀 0. DB를 쓰지 않는다. 닉네임 생성·충돌 재시도·중복 이메일, 비밀번호 길이 경계·종류 부족·허용되지 않은 문자·정상 입력, 72바이트, 증표·약관 거절을 포함한다.
- `./gradlew localMysqlTest`와 `./gradlew localSmtpTest`는 실행하지 않았다. Docker 데몬이 꺼져 있고 3306이 닫혀 있으며 `DB_PASSWORD`와 `.env`가 없다. 닉네임 충돌의 실제 MySQL 유니크 제약과 SMTP 수신 가입은 이번 실행으로 확인하지 못했다.
- 커밋, 푸시, PR 수정은 하지 않았다.

## 2026-11-30

- 이슈 #4, Draft PR #5, worktree `feature/4-emailSignUp`. `feature/6-emailLogIn`의 미커밋 변경은 그대로 두었다. 새 이슈와 브랜치는 만들지 않았다. 공유 Dev·Prod DB와 레포 Secret은 쓰지 않았다.
- 로컬 Docker가 동작했다. 꺼져 있던 `mysql-server`는 시작하지 않고, 로컬 전용 컨테이너 `member-mysql`(MySQL 8.0, `127.0.0.1:3306`)를 새로 만들었다. 비밀번호는 프로세스 환경변수로만 넘겼고 파일에는 적지 않았다.
- `docs/sql/member-schema.sql` 다음 `docs/sql/email-verification-limit.sql`을 이 컨테이너에만 적용했다. `member` 테이블 11개, `terms_document` 4건, `email_verification_limit` 1개, `uk_member_nickname` 1개를 확인했다.
- 기존 `rejectsDuplicateEmailAndRetriesNicknameCollision`은 닉네임 후보를 고정해 충돌을 만들지만, 중복 이메일의 재시도 횟수와 증표 소비 횟수는 보지 않았다. 그 검증만 보강했다. 중복 이메일은 `409`/`4009`이고 `next()`가 한 번이며 소비된 증표는 1건이다. 첫 닉네임이 기존 회원과 같으면 `uk_member_nickname`으로 그 저장이 롤백되고, 다음 후보로 가입 `201`이 된다. 신규 회원은 1건, 응답 닉네임과 DB 닉네임이 같고, 점유한 닉네임 행은 1건이며, 가입 증표의 `member_uuid` 연결은 저장된 회원과 같은 1건이다.
- 변경 파일: `EmailSignupLocalMysqlTest`, `docs/ai-log.md`. 닉네임 생성 구현과 문서의 기존 미커밋 변경은 유지했다.
- `./gradlew localMysqlTest` 25건 통과, 실패 0, 건너뜀 0. `./gradlew localSmtpTest` 1건 통과, 실패 0, 건너뜀 0. GreenMail은 닉네임 없는 요청으로 발송, 수신, 확인 200, 가입 201을 통과했고 응답 닉네임과 DB 닉네임이 같다. 메일 계정은 비우고 STARTTLS는 껐다. 테스트 행은 지웠다. 회원·챌린지·한도 행은 0건이고 약관 시드는 4건이다.
- `./gradlew test`는 이번 실행에 포함하지 않았다. 커밋, 푸시, PR 수정은 하지 않았다.

## 2026-11-30

- 이슈 #4, Draft PR #5, worktree `feature/4-emailSignUp`. `feature/6-emailLogIn`의 미커밋 변경은 그대로 두었다. 새 이슈와 브랜치는 만들지 않았다. 공유 Dev·Prod DB와 레포 Secret은 쓰지 않았다.
- 확인과 가입은 앞뒤 공백을 뺀 요청 이메일이 챌린지에 저장된 발송 주소와 같을 때만 받는다. DB가 대소문자를 같게 보아도 다른 철자는 거절한다. 회원 중복 검사와 저장은 그 발송 주소를 쓴다. 이메일을 소문자로 바꾸거나 collation은 바꾸지 않았다.
- 인증 제한 행은 발송에서만 만든다. 확인은 기존 행만 잠그고, 행이 없으면 `400`/`4008`이다. 잘못된 번호의 실패 횟수 저장과 발송·확인의 잠금 순서는 유지했다.
- `confirmationRequested()`는 `verificationCode != null`이다. 필드가 없으면 발송이다. 빈 문자열과 공백은 확인의 6자리 검사에서 `400`/`4007`이고, 메일을 보내거나 새 챌린지를 만들지 않는다.
- 로컬 재현은 README의 Windows Git Bash 절차, Swagger 순서는 `docs/email-signup-api-examples.md`다. 기본 `standalone`은 Swagger만 열리고 DB 연결은 없다.
- 변경 파일: `EmailVerificationService`, `EmailVerificationRequestDto`, `EmailVerificationController`, `AuthService`, `AuthController`, `EmailVerificationServiceTest`, `AuthServiceSignupTest`, `EmailSignupLocalMysqlTest`, `README.md`, `docs/email-signup-api-examples.md`, `docs/ai-log.md`.
- `./gradlew test` 42건 통과, 실패 0, 건너뜀 0. DB와 외부 SMTP를 쓰지 않는다.
- `./gradlew localMysqlTest` 28건 통과, 실패 0, 건너뜀 0. 로컬 `member-mysql`이다. 발송 주소와 다른 철자는 확인 `4008`로 증표가 없고, 가입 `4004`로 회원과 증표 소비가 없다. 같은 주소 가입 `201`의 회원 이메일은 발송 주소와 같다. 발송 이력이 없는 확인은 제한 행과 챌린지를 만들지 않는다. 빈 번호와 공백은 `4007`이고 기존 증표로 가입된다. 테스트 행은 지웠다.
- `./gradlew localSmtpTest` 1건 통과, 실패 0, 건너뜀 0. GreenMail이다. 메일 계정은 비우고 STARTTLS는 껐다.
- 실제 HTTP는 `local` 프로필과 기존 `member-mailpit`(수신함 `127.0.0.1:8025`, 호스트 SMTP `1026`)다. 약관 `200`에서 필수 3건, 발송 `201`에 증표 없음, Mailpit 수신, 다른 철자 확인 `4008`, 같은 주소 확인 `200`, 빈 번호·공백 `4007`, 이력 없는 확인 `4008`과 행 없음, 다른 철자 가입 `4004`, 같은 주소 가입 `201`과 DB의 발송 주소·닉네임 일치를 확인했다. 검증 행은 지웠다. Dev SMTP 실발송과 Gateway는 하지 않았다.

## 2026-11-30

- 이슈 #4, Draft PR #5, worktree `feature/4-emailSignUp`. `feature/6-emailLogIn`의 미커밋 변경은 그대로 두었다. 새 이슈와 PR은 만들지 않았다. 공유 Dev·Prod DB와 레포 Secret은 쓰지 않았다.
- 로컬 전용 `scripts/run-signup-local.sh`를 추가했다. Git Bash에서 `bash scripts/run-signup-local.sh`로 테스트 MySQL `127.0.0.1:13306`, Mailpit SMTP `11025`, 수신함 `18025`, 회원 앱 `127.0.0.1:18080`을 띄운다. 빈 테스트 DB에만 스키마와 한도 SQL을 적용하고, 정상이면 재사용한다. 비밀번호는 출력하지 않는다.
- README와 `docs/email-signup-api-examples.md`에 한 줄 실행과 Swagger 순서를 연결했다. Example Value와 Execute 뒤 Server response를 구분하고, 첫 확인은 약관 `200`과 4건이다. Dockerfile, GitHub Actions, 기본 프로필, Dev·Prod 설정은 바꾸지 않았다.
- `.git`이 없고 경로에 공백이 있는 복사본에서 새 테스트 DB로 실행했다. 약관 `200` 4건, 발송 `201`, Mailpit 수신, 확인 `200`, 닉네임 없는 가입 `201`이었다. 테스트 DB는 회원 1, 자격 증명 1, 동의 3, 소비된 증표 1, 약관 4였다. 앱을 끈 뒤 재실행하니 SQL을 다시 넣지 않았고 약관 4건과 회원 1건이 유지됐다.
- 일부만 적용된 DB의 누락 안내 분기는 실제 DB로 실행하지 않았다. 기존 `member-mysql`과 `8080` 앱은 변경하지 않았다. 커밋, 푸시, PR 수정은 하지 않았다.

## 2026-11-30

- 이슈 #4, Draft PR #5, worktree `feature/4-emailSignUp`. `feature/6-emailLogIn`의 미커밋 변경은 그대로 두었다. Dev·Prod 설정과 배포는 바꾸지 않았다. 계정 비밀번호는 프로세스 환경변수로만 넘겼고 파일, 로그, Git에는 적지 않았다.
- 로컬 실발송 앱은 `local` 프로필, 기존 `member-mysql`, `MAIL_SMTP_STARTTLS=true`, 포트 `18081`이다. 기동 후 `GET /api/v1/terms`는 `200`이고 필수 약관 3건이다. 사용자가 확인한 수신 주소로 SIGNUP 인증 메일 1통은 `201`이고 응답에 `verificationToken`은 없다. 앱 로그에 발송 실패는 없다.
- 사용자는 그 메일을 받은 뒤 인증 확인 200과 가입 201을 Swagger에서 직접 확인했다. 로컬 MySQL의 최신 회원 1건은 `ACTIVE`이고 이메일 인증 시각이 있다. 닉네임은 12자 영문 소문자·숫자다. 비밀번호 해시는 BCrypt 형식 1건이고 6자리 원문이 아니다. 필수 약관 SERVICE, PRIVACY, PAYMENT 동의 3건이 그 회원에 연결됐다. SIGNUP 증표는 1회 소비되어 회원에 연결됐고 저장값은 해시이다. 이메일, 인증번호, 증표, 비밀번호 값은 기록하지 않았다. 회원은 3건에서 4건이 됐다.
- 로컬 Mailpit 검증은 이전 기록 그대로다. 이번 결과는 로컬 앱의 실제 업체 발송이다. Dev 실발송과 Gateway는 하지 않았다.

## 2026-11-30

- 이슈 #4, Draft PR #5, worktree `feature/4-emailSignUp`. 로그인 작업 트리의 미커밋 변경은 그대로 두었다. 새 가입 PR은 만들지 않았다. Dockerfile, GitHub Actions, 앱 기본 프로필, Dev·Prod 설정, 공유 DB, Secret은 바꾸지 않았다.
- `scripts/run-signup-local.sh`는 로컬에만 있었고 원격 #5에는 없었다. 스크립트 본문은 수정하지 않고 이번 커밋에 포함한다. `.cursor/rules/member-service.mdc`에 로컬 검증 환경 유지 기준만 추가했다. 팀 공통 룰은 바꾸지 않았다.
- README 첫 실행은 시작 명령, 출력되는 Swagger·Mailpit 주소, `GET /api/v1/terms` `200`과 약관 4건을 앞에 두었다. 요청 순서는 `docs/email-signup-api-examples.md`에 있고, 그 순서는 필수 약관 ID, 발송 `201`, 메일 수신, 확인 `200`과 `verificationToken`, 가입 `201`이다.
- 이전 결과와 구분한다. 위 2026-11-30 기록의 ZIP 복사본 최초 실행·재실행과 로컬 실메일은 그 시점의 결과다. 이번 실행은 `bash -n scripts/run-signup-local.sh` 통과와 `git diff --check` 통과뿐이다. 시작 스크립트는 다시 실행하지 않았다.

## 2026-11-30

- 이슈 #4, Draft PR #5, worktree `feature/4-emailSignUp`. 로그인 작업 트리는 수정하지 않았다. 새 가입 PR은 만들지 않았다. 가입 서비스의 약관 검증은 유지했다.
- Swagger 요청 예시를 실제 순서에 맞췄다. `POST /api/v1/email/verifications`의 기본 예시는 `1. 인증번호 발송`이고 `email`, `purpose: SIGNUP`만 있다. `2. 인증번호 확인`은 같은 주소와 `SIGNUP`, 자리표시 인증번호다. `POST /api/v1/auth/signup`의 `3. 최종 가입`은 같은 예시 주소, 테스트 비밀번호, `preferredLanguage: ko`, 시드 필수 약관 SERVICE, PRIVACY, PAYMENT 3건이다. `verificationToken`만 확인 200 값으로 바꾼다. `PASSWORD_RESET` 요청 예시는 없다. 발송 201에는 증표가 없고 확인 200에만 있다. 429는 `timestamp`, `status`, `code`, `message`다.
- 시작 명령은 Gmail SMTP `smtp.gmail.com:587`과 STARTTLS다. Mailpit은 띄우지 않는다. README와 `docs/email-signup-api-examples.md`를 같은 순서로 맞췄다. 실제 주소, 앱 비밀번호, 인증번호, 증표는 문서와 예시에 넣지 않았다.
- 이전 결과와 구분한다. 위 기록의 로컬 실메일은 Gmail 실발송 201, 외부 수신, 확인 200, 가입 201이다. 이번 문서·예시 수정에서는 실메일을 다시 보내지 않았다.
- 이번 검증은 `./gradlew test` 42건 통과, 실패 0, 건너뜀 0이다. `git diff --check`는 통과했다. `standalone` 프로필 포트 18082의 `/v3/api-docs`에서 요청 예시 3개와 필수 약관 3건이 보였고 Swagger UI는 200이었다. 확인 후 그 앱은 종료했다.

## 2026-12-01

- 이슈 #9, 브랜치 feature/9-shippingAddress. origin/develop(500893d) worktree. #7·#8은 합치지 않았다. 원본 feature/6-emailLogIn의 개인 룰·bin 변경은 그대로 두었다.
- POST/GET /api/v1/users/{userId}/address를 DB 등록·목록 조회로 연결했다. 회원 존재 확인과 member_uuid 소유 목록만 반환한다. 기본 배송지는 회원당 1개다. 기본 배송지 삭제는 엔티티에서 거절한다(4014). 팀 명세에 수정·삭제 API는 없어 등록·목록만 구현했다. JWT 본인 확인은 #7 머지 후 연결한다.
- ./gradlew test 47건 통과, 실패 0. ./gradlew localMysqlTest AddressLocalMysqlTest 2건 통과, 실패 0. 대상은 로컬 테스트 MySQL 127.0.0.1:13306이다.
- 이슈 #12, 브랜치 `feature/12-localRunFlyway`, 기준 `origin/develop` `500893d`. #7·#10·#11과 통합 worktree, `feature/6-emailLogIn` 미커밋 변경은 그대로 두었다. 공유 Dev·Prod에는 배포하거나 SQL을 적용하지 않았다.
- 기본 프로필은 `local`이다. DB 없는 테스트만 `standalone`이다. Flyway 11.14.1이 JDBC URL의 스키마에 V1~V3를 적용하고 Hibernate는 `validate`다. `baseline-on-migrate`는 꺼 두었다. `member_query`는 마이그레이션에 없다. 시작 스크립트 `scripts/run-signup-local.sh`는 제거했다.
- `prod`는 데이터소스, JPA validate, Flyway를 켠다. `Deploy-Dev`는 Dev `user` 스키마 확인 전이라 주석이다. 주석 안 `docker run`과 활성 `Deploy-Prod`는 프로필, DB, Gmail SMTP, 회원 서비스 JWT를 컨테이너에 넣는다.
- `./gradlew test` 42건 통과, 실패 0, 건너뜀 0. DB를 쓰지 않는다.
- 로컬 bootRun은 이미 떠 있던 MySQL 8.0.46의 빈 스키마 `member_run_check`다. 3306은 수신 중이 아니었고 `member-mysql`은 꺼져 있었다. 기존 `member` 회원 6건과 `member_query`는 바꾸지 않았다. 그 스키마에는 `flyway_schema_history`가 없다.
- 첫 기동에서 V1~V3 적용, 약관 200 4건, Swagger `http://127.0.0.1:8080/swagger-ui.html` 200. 재시작 로그는 `Schema member_run_check is up to date`이고 이력 3건, 회원 0건이 유지됐다.
- 같은 이미지 `user-service:local-run`의 dev 프로필은 이미 적용된 스키마에서 이력이 늘지 않았고 약관 200, Swagger 200이었다. prod 프로필은 빈 `member_run_prod`에 V1~V3를 적용하고 약관 200, Swagger와 api-docs는 404였다. 확인 후 그 컨테이너와 임시 네트워크는 제거했다. `user-signup-mysql`은 유지했다.
- 실메일 발송, 인증 확인, 가입, 로그인 Bearer는 아직이다. 로그인은 develop에 없고 #7 변경은 이 브랜치에 넣지 않았다. Mac 실기동과 공유 Dev·Prod 배포는 하지 않았다.

## 2026-12-01

- 집 PC `C:\Users\study\member_repo`. origin은 `Spharos8th-SparkTeam/backend-user`. `feature/4-emailSignUp`은 작업 트리가 깨끗해서 그 자리에서 `feature/12-localRunFlyway`를 원격 추적 브랜치로 받았다. 기준 SHA는 `0ee18eaa35d8465cce4307ec23f39197fdcfb033`이고 원격 후속 커밋은 없었다. 옛 4번 미커밋 변경과 로컬 #13 분기 커밋은 없었다. reset, clean, 브랜치 삭제는 하지 않았다.
- Flyway 의존성과 dev, prod, standalone의 자동 적용을 제거했다. `ddl-auto: validate`는 유지했다. 빈 스키마용 초기 SQL은 `docs/sql/member-init.sql`이고 `USE`가 없다. `Deploy-Dev`는 주석인 채로 두었다. Dev/Prod `docker run`의 DB, SMTP, JWT 주입은 유지했다. 공유 DB SQL과 배포는 하지 않았다. PR #7은 열려 있어 로그인 코드는 가져오지 않았다.
- 집 PC의 MySQL84는 원래 중지여서 확인하려고 켰다. `root`와 Workbench에 기억된 `market`은 비밀번호 없이 거부됐다. 앱 환경변수 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`와 `.env`는 없었다. 데이터 디렉터리의 사용자 스키마는 `firstdb`뿐이고 `department`, `professor`, `student`가 있어 초기 SQL을 적용하지 않았다. 빈 회원 스키마는 없었다. bootRun, 약관 200, Swagger는 실행하지 않았다. MySQL84는 켠 상태로 두었다.
- Gmail 실발송, 전체 테스트, 글로벌 예외 처리는 하지 않았다.

## 2026-12-01

- 이슈 #6, 브랜치 feature/6-emailLogIn. origin/develop(PR #5 머지 500893d)을 merge했다. 가입 worktree는 수정하지 않았다. rebase, cherry-pick, 강제 푸시는 하지 않았다. 가입 후 자동 로그인은 추가하지 않았다.
- 충돌 해결: AuthService, ErrorCode, AuthServiceSignupTest, README.md, docs/ai-log.md. 가입의 닉네임 생성·비밀번호 규칙·이메일 주소 일치·STARTTLS와 로그인의 RS256·Bearer·본인 권한·JWT 미설정 401을 함께 유지했다.
- ./gradlew test 61건 통과, 실패 0, 건너뜀 0. ./gradlew localMysqlTest 36건과 ./gradlew localSmtpTest 1건은 DB_PASSWORD 없음과 Docker 데몬 미기동으로 전부 건너뛰었다.

## 2026-12-01

- 이슈 #6, 브랜치 feature/6-emailLogIn. origin/develop는 PR #5 머지 500893d를 포함한다. 시작 시 작업 트리는 푸시된 0acfbb2와 같았고 그 이후 변경은 없었다. 새 이슈는 만들지 않았다. Dockerfile, GitHub Actions, Dev·Prod 설정, 공유 DB는 바꾸지 않았다.
- `scripts/run-login-local.sh`를 추가했다. 테스트 MySQL 준비, SQL 재실행 검사, Gmail 입력은 `scripts/local-runtime-common.sh`로 모았고 가입 명령도 그 파일을 쓴다. 로그인 모드에서만 RS256 키를 만들어 `JWT_PRIVATE_KEY`, `JWT_PUBLIC_KEY`, `JWT_ISSUER`, `JWT_AUDIENCE`, `JWT_ACCESS_TOKEN_TTL`을 그 실행의 앱 프로세스에만 넘긴다. `--login-only`는 메일 없이 기존 계정으로 로그인만 확인한다. 키와 앱 비밀번호는 화면, 로그, 저장소에 남기지 않는다.
- Swagger에 HTTP Bearer `bearerAuth`를 넣었다. Authorize에는 토큰 문자열만 넣는다. 가입 201은 계정 생성이고 토큰은 로그인 200에서 받는다.
- `bash -n`과 `git diff --check`는 통과했다. `./gradlew test` 61건 통과, 실패 0, 건너뜀 0. `./gradlew localMysqlTest` 36건 통과, 실패 0, 건너뜀 0. 대상은 로컬 테스트 MySQL `127.0.0.1:13306`이고 기존 회원 2건과 약관 4건은 유지됐다.
- `.git`이 없고 경로에 공백이 있는 복사본에서 `bash scripts/run-login-local.sh --login-only`를 실행했다. 앱 `127.0.0.1:18080`, MySQL `127.0.0.1:13306`만 열렸다. 기존 로컬 회원으로 로그인 200과 Bearer, 본인 조회 200, 토큰 없음 401/4103, 타인 UUID 403/4300을 확인했다. 계정, 인증번호, 토큰 값은 기록하지 않았다. Gmail 실발송은 하지 않았다. 포트 사용 중 분기는 실행하지 않았다.

## 2026-12-01

- 이슈 #6, PR #7, 브랜치 `feature/6-emailLogIn`. 원격 HEAD `543821c`와 같았다. 로컬 개인 룰, 교차검증 기록, 통합 worktree는 커밋하지 않았다. #10·#11과 다른 레포는 수정하지 않았다.
- 앱 출력은 boot.log에 쓰기 전에 `BEGIN`부터 대응 `END`까지 제거한다. 여러 줄 PEM, 리터럴 `\n` PEM, END 전 중단은 가짜 키로 확인했고 정상 로그는 남았다. 실제 키는 쓰지 않았다.
- `.env.example`의 JWT 키 값은 비웠다. PEM 형식은 주석에 두었다. 키 없는 기동은 가입 공개 경로가 열리고 보호 GET·HEAD가 401임을 테스트로 확인했다.
- 보호된 GET의 HEAD를 같은 인증 체인에 넣었다. 본인 토큰의 GET·HEAD는 200, 토큰 없는 HEAD는 401이다. 공개 약관 HEAD와 가입 경로는 유지했다.
- 가입 201 다음 프론트가 로그인을 한 번 호출하고, 토큰은 로그인 200의 `Authorization`이다. 가입 토큰 발급은 추가하지 않았다.
- 정지·탈퇴는 새 로그인만 401/4101·4102로 거절한다. 기존 토큰의 본인 조회는 회원 행이 있으면 상태를 다시 보지 않는다. 이번 코드에서 확정하지 않았다.
- `bash -n`과 `git diff --check`는 통과했다. `EmailLoginAccessTest` 5건, `EmailLoginNotConnectedTest` 3건 통과. `./gradlew test` 62건 통과, 실패 0, 건너뜀 0. Gmail 실발송, Gateway, 프론트, 배포는 다시 하지 않았다.

## 2026-12-02

- 이슈 #9, PR #11, 브랜치 `feature/9-shippingAddress`. `origin/develop`의 #7 인가를 머지했다. 등록·목록은 유지하고 `PATCH`·`DELETE /api/v1/users/{userId}/address/{addressId}`를 추가했다. 수정 성공은 200, 삭제 성공은 204다. 기본 삭제는 4014, 기본 해제는 스키마가 0건을 허용하지만 삭제 규칙과 맞춰 합의 전 4015로 거절한다. 없는 배송지는 404 대역이 없어 400/4000, 다른 회원 주소는 임시 403/4300을 재사용한다. 삭제는 `deleted_at`이다.
- 수정·삭제 두 행은 이 저장소 `docs/api-specification-fixed.csv`에 넣었다. 4300 번호는 공유 명세 비고에 넣지 않았다.
- `AddressServiceTest` 7, `AddressAccessTest` 3, `RequestDtoBindingTest` 6, `UserServiceApplicationTests` 1 통과. `localMysqlTest`의 `AddressLocalMysqlTest` 3건은 `127.0.0.1:13306` `member`에서 통과했고 이번 픽스처만 지웠다. Swagger 수동, 가입, 배포는 하지 않았다.

## 2026-12-02

- 이슈 #9, PR #11. README에 `run-login-local.sh --login-only`부터 등록 201, 목록의 addressId, 수정 200, 재조회, 비기본 삭제 204, 목록 제외와 401·403·4014를 적었다. Swagger와 `docs/api-specification-fixed.csv`의 경로·본문·성공 상태는 같다. 기본 해제 4015와 없는 배송지 400/4000은 현재 구현으로만 적고 코드는 바꾸지 않았다. 위 테스트 결과를 그대로 썼다. 앱과 테스트는 다시 실행하지 않았다.
- 이슈 #12, PR #13, 브랜치 `feature/12-localRunFlyway`. 인계 `48d0d80`을 반영하고 `origin/develop` `9ca155a`(PR #7 머지)와 합쳤다. 일반 실행은 `bootRun`과 `local` 프로필이다. 커스텀 시작 스크립트는 일반 실행 절차에서 뺐다.
- 캠프 PC의 기존 `user-signup-mysql` `127.0.0.1:13306`에 빈 스키마 `member_boot_check`만 만들고 `docs/sql/member-init.sql`을 한 번 적용했다. 테이블 6개와 약관 4건이다. `member` 11, `member_query` 1, `member_run_check` 7, `member_run_prod` 7은 그대로다. 공유 Dev·Prod는 적용하지 않았다.
- 인계 커밋 bootRun은 포트 8080에서 `GET /api/v1/terms` 200, 약관 4건, Swagger 200이었다.
- develop 병합 뒤 같은 스키마로 다시 bootRun했다. 포트 8081, `GET /api/v1/terms` 200, SERVICE·PRIVACY·PAYMENT·MARKETING, Swagger 200. Gmail 실발송, 로그인 Bearer, 전체 테스트, 배포는 하지 않았다.

## 2026-12-02

- 이슈 #12, PR #13, `72da45b`. 8080은 인계 `48d0d80`, 8081은 최종 코드다. 둘 다 `127.0.0.1:13306`의 `member_boot_check`를 본다. 기존 프로세스는 종료하지 않았다.
- 로컬 Run 설정에만 재사용 RS256 키와 `JWT_ISSUER=http://user-service.local`, `JWT_AUDIENCE=respark`, `JWT_ACCESS_TOKEN_TTL=PT30M`을 넣었다. 키와 DB 비밀번호는 커밋하지 않았다.
- 같은 스키마로 일반 `bootRun`을 포트 8082에 띄웠다. `GET /api/v1/terms` 200, 약관 4건, Swagger 200. 회원 0건이라 로그인 200과 본인 조회는 실행하지 않았다. 앱 로그에 키는 없다.
- README 상단에 DB만 확인과 실제 로그인 경로를 나눴다. 전체 테스트, 배포, PR 갱신은 하지 않았다.

## 2026-12-02

- 이슈 #12, PR #13, `feature/12-localRunFlyway`. 다른 worktree와 `feature/6-emailLogIn` 미커밋은 그대로 뒀다. 기본 포트는 `0`이고 `SERVER_PORT`로 고정할 수 있다. `local`은 `dev`를 읽지만 Eureka 기본값은 꺼짐이다. `EUREKA_CLIENT_ENABLED=true`와 `http://localhost:8761/eureka/`일 때만 로컬 등록한다. Spring Cloud `2025.1.5`의 Eureka Client를 Boot `4.0.10`에 맞췄다. `JWT_ISSUER`는 `http://user-service.local`로 포트와 분리했다.
- 기존 `user-signup-mysql` `127.0.0.1:13306`의 `member_boot_check`를 재사용했다. 테이블 6, 회원 0, 약관 4다. SQL은 다시 적용하지 않았다. `member` 11, `member_run_check` 7, `member_run_prod` 7은 그대로다.
- Eureka를 끈 `bootRun`은 Tomcat `57614`였다. `GET /api/v1/terms` 200, SERVICE·PRIVACY·PAYMENT·MARKETING, Swagger 200. `8761` 등록 목록에 `USER-SERVICE`는 없었다.
- 로컬 Eureka를 켠 재실행은 Tomcat `63574`였다. `USER-SERVICE`는 `UP`이고 등록 포트 `63574`, 주소 `http://localhost:63574/`다. 그 주소의 약관은 200이다. 인스턴스 id에는 포트를 넣지 않는다. 키와 토큰은 기록하지 않았다.
- 가입 201, 로그인 200 Bearer, 본인 조회 200은 Gmail 앱 비밀번호와 인증번호가 없어 아직이다. `./gradlew test`는 62건 중 9건이 `localhost:3306` 연결 거부로 실패했다. `standalone` 테스트는 통과했다. 배포와 `gradle.yml`은 수정하지 않았다.

## 2026-12-02

- `./gradlew test` 실패 9건은 `EmailLoginAccessTest` 5, `EmailLoginNotConnectedTest` 3, `EmailLoginAuthorizationDeliveryTest` 1이다. 활성 프로필이 없어 기본 `local`+`dev`로 떨어졌고, DB 설정은 `application-dev.yml`의 `jdbc:mysql://localhost:3306/member`다. `DB_URL`은 없었다. 3306 연결 거부다. 저장소를 목으로 두는 테스트라 격리 DB로 옮기지 않았다.
- 같은 조건의 `origin/develop`은 기본 프로필 `standalone`이라 같은 9건이 통과했다. 이번 기본 프로필 변경의 회귀다. 세 클래스에 `@ActiveProfiles("standalone")`만 넣었다.
- 수정 후 `./gradlew test` 62건 통과, 실패 0, 건너뜀 0이다. 세 클래스 로그는 `standalone`이다.
- IntelliJ `UserServiceApplication`은 `local`, `member_boot_check`, JWT, Eureka 꺼짐이다. SMTP와 `DB_PASSWORD`는 그 설정과 `.env`에 없다. 실메일 가입, 로그인 200, 본인 조회는 미검증이다. 푸시는 하지 않았다.

## 2026-12-02

- 이슈 #12, PR #13, 브랜치 `feature/12-localRunFlyway`. 커스텀 시작 스크립트 없이 저장소 루트 `.env`와 `bootRun`으로 띄운 Swagger `http://127.0.0.1:63641/swagger-ui.html`에서 기존 가입 계정으로 로그인 200, `Authorization: Bearer` 발급, 같은 토큰으로 본인 조회 200을 확인했다. 활성 프로필은 `local`이다. 계정과 토큰 값은 기록하지 않았다.
- README와 `.env.example`은 최종 프로필과 같다. `local`은 `dev`를 켜지 않고 datasource는 `application-local.yml`이다. Eureka 기본값은 꺼짐이고, `JWT_ISSUER`는 `http://user-service.local`이며 포트 기본값은 `0`이다. `.env.example`은 고치지 않았다.
- `./gradlew test` 62건 통과, 실패 0, 건너뜀 0이다. `.env`는 Git 추적과 diff에 없고, diff에 비밀값은 없다. 63641 앱은 유지했다. 푸시와 머지는 하지 않았다.
- `gradle.yml`은 수정하지 않았다. develop 대비로 주석인 Deploy-Dev에 MAIL·JWT Secret 이름과 빈 값 검사, Gmail SMTP 고정값을 넣었다. 활성 Deploy-Prod는 같은 항목의 `*_PROD` Secret을 컨테이너에 넣고, 없으면 job이 실패한다. 비밀값 원문은 diff에 없다. Deploy-Dev는 주석이라 공유 Dev는 배포되지 않는다. Prod Secret 존재와 배포 활성화는 팀 검토다. 가입 201, 팀원 PC 재현, 실제 Dev 배포는 이번 확인에 넣지 않았다.

## 2026-12-02

- 이슈 #12, PR #13. README에 기존 MySQL, `member-init.sql` 한 번, `.env.example` 복사, Windows·macOS `bootRun`, 기동 로그 포트의 Swagger, 약관 → 가입 → 별도 로그인 → 본인 조회 순서를 적었다. 기록은 기존 계정 로그인 200·Bearer·본인 조회 200과 `./gradlew test` 62건이다. 신규 가입 201, 팀원 PC, Dev는 미검증이다. `gradle.yml` 차이는 배포 담당자 확인으로 적고 파일은 바꾸지 않았다. 앱과 테스트는 다시 실행하지 않았다.

## 2026-12-02

- 이슈 #12, PR #13, `feature/12-localRunFlyway`. `.env.example`의 `MAIL_HOST` 기본값을 비웠다. 약관 조회는 기존 MySQL 접속값만, 실메일 가입은 `MAIL_HOST=smtp.gmail.com`과 SMTP, 로그인·본인 조회는 JWT 키 쌍과 발급 설정이다.
- 개인 `.env`와 기존 앱은 유지했다. 별도 실행만 example을 복사해 `127.0.0.1:13306`의 `member_boot_check` 접속값을 채웠다. SQL은 다시 적용하지 않았다. 프로세스·사용자·시스템 환경변수에 SMTP·JWT는 없었고 IDE Run 구성은 쓰지 않았다.
- `bootRun` Tomcat `56109`의 `GET /api/v1/terms`는 200, 약관 4건(SERVICE, PRIVACY, PAYMENT, MARKETING)이다. 로그에 SMTP 호스트와 개인키 헤더는 없었다. 로그인 200·Bearer·본인 조회 200과 `./gradlew test` 62건은 이전 검증이라 반복하지 않았다. `gradle.yml`은 바꾸지 않았다.

## 2026-12-02

- 이슈 #12, PR #13, `feature/12-localRunFlyway`. 공통 `server.port`를 `0`, `forward-headers-strategy`를 `framework`로 맞췄다. `SERVER_PORT` 자리표시는 뺐다. Dev Eureka, `user-service` 이름, RS256 `JWT_*`, 회원 DB 설정은 유지했다. `gradle.yml`, Gateway, 공유 DB, Dev·Prod 배포는 수정하지 않았다.
- 개인 `.env`와 기존 앱은 유지했다. DB 접속값만 넣은 별도 `bootRun`은 프로필 `local`, Eureka 꺼짐, `127.0.0.1:13306`의 `member_boot_check`다. Tomcat `65364`의 `GET /api/v1/terms`는 200, 약관 4건(SERVICE, PRIVACY, PAYMENT, MARKETING)이다. 로그인 200·본인 조회 200은 이전 검증이다.
- 작업 디렉터리 `.env`의 `SERVER_PORT=59992`는 포트로 쓰이지 않았고 Tomcat은 `60606`이었다. 약관 확인에는 쓰지 않았다. 이 PC의 프로세스·사용자·시스템 환경에는 `SERVER_PORT`가 없었다. 푸시와 머지는 하지 않았다.

## 2026-12-02

- 이슈 #12, PR #13, `feature/12-localRunFlyway`. `.env.example` 로컬 `DB_URL`에 `serverTimezone=Asia/Seoul&characterEncoding=UTF-8`을 붙였다. README Dev 예시는 `jdbc:mysql://mysql/user?serverTimezone=Asia/Seoul&characterEncoding=UTF-8`이고, 실제 URL은 워크플로 Secret에 둔다. 공통 springdoc 경로와 `persist-authorization`을 YAML로 명시했다. Prod Swagger 비활성화는 유지했다.
- Dev Eureka 등록·조회, `http://eureka:8761/eureka/`, IP 우선, 인스턴스 id는 이미 요청과 같아 수정하지 않았다. 서비스 이름은 `user-service`다. `JWT_ACCESS_TOKEN_TTL` 로컬 예시는 `PT30M`이다. 1시간 확정 근거는 없었다.
- 개인 `.env`와 기존 앱은 유지했다. DB 접속값만 넣은 별도 실행은 Tomcat `51963`에서 Swagger 200, `/v3/api-docs` 200, `persistAuthorization` true, 약관 200과 4건이다. 브라우저 토큰 유지는 확인하지 않았다. 로그인 200과 본인 조회 200은 이전 검증이다.

## 2026-12-02

- 이슈 #12, PR #13, `feature/12-localRunFlyway`. `application-local.yml`과 `application-dev.yml`의 기본 JDBC URL에 `serverTimezone=Asia/Seoul&characterEncoding=UTF-8`을 붙였다. 외부 `SPRING_DATASOURCE_URL` 또는 `DB_URL`이 있으면 그 전체 URL이 우선한다. Dev·Prod Secret에는 같은 옵션을 포함한 전체 URL을 넣는다고 README에 적었다. `prod` 기본 URL은 없다.
- `.env.example`과 README의 `JWT_ACCESS_TOKEN_TTL` 로컬 예시를 `PT1H`로 바꿨다. 예제 만료 3600000ms와 같다. RS256 구현은 유지했다. Dev·Prod도 1시간이면 `JWT_ACCESS_TOKEN_TTL`, `JWT_ACCESS_TOKEN_TTL_PROD`에 `PT1H`를 넣는다.
- server, springdoc, Dev Eureka는 유지했다. 개인 `.env`, GitHub Secret, `gradle.yml`은 수정하지 않았다. 앱은 다시 실행하지 않았다.

## 2026-12-02

- 이슈 #12, PR #13. 공통 `server.port: 0`은 유지했다. `application-prod.yml`만 `8080`이다. 활성 Deploy-Prod는 `SERVER_PORT`를 넘기지 않고 Prod Eureka 기본은 꺼짐이다. `gradle.yml`과 운영 배포는 바꾸지 않았다.
- 옛 로컬 스키마용 `docs/sql/email-verification-limit.sql`을 추가했다. `CREATE TABLE IF NOT EXISTS`만 있고 회원·약관 INSERT는 없다.
- 격리 컨테이너 `127.0.0.1:13316`의 `member_patch`에 회원 2행, 약관 2행을 넣은 뒤 보완 SQL을 두 번 적용했다. 테이블은 `email_verification_limit`만 늘었고 행 수는 그대로다. 같은 이름인데 컬럼이 `id`뿐인 테이블은 바뀌지 않았다. 확인 후 컨테이너는 지웠다. 공유 DB는 실행하지 않았다.
- 프로필 기동: `prod`는 Tomcat 초기 포트 `8080`이었고, 이미 쓰이던 `8080` 때문에 뜨지 못했다. `local`은 초기 포트 `0`, 실제 포트 `53131`이었다. `dev`는 초기 포트 `0`까지 보고 JPA 초기화에서 끝났다. 운영 서버는 기동하지 않았다.

## 2026-12-02

- 이슈 #12, PR #13. 공통 포트 `0`은 유지했다. `application-prod.yml`은 Eureka 등록·조회를 켜고 `http://eureka:8761/eureka/`와 IP 우선을 적었다. Deploy-Prod는 같은 값을 주입하고, Gateway `127.0.0.1:8000`의 `GET /api/v1/terms` 또는 `GET /user-service/api/v1/terms`가 200일 때만 성공한다. 운영 배포는 실행하지 않았다.
- `docs/sql/member-init.sql`에서 프로시저 생성 전 `DROP PROCEDURE`를 뺐다. `CALL` 뒤의 `DROP`은 남겼다. 옛 로컬 스키마용 `email-verification-limit.sql`과 초기화 권한 안내는 유지했다.
- 격리 MySQL 8.0 `127.0.0.1:13327`의 빈 `member_init_check`에 `CREATE`, `CREATE ROUTINE`, `INSERT`만 있는 계정으로 초기 SQL을 한 번 적용했다. `automatic_sp_privileges`는 1이었다. 테이블 6개와 약관 4건이 생겼고 프로시저는 남지 않았다. 확인 후 컨테이너는 지웠다. 공유 DB는 실행하지 않았다.
- 첫 배포 전에 운영 `user` 스키마의 매핑 테이블 확인은 그대로다. Gateway 호출과 운영 기동은 하지 않았다.

## 2026-12-02

- 이슈 #9, PR #11, `feature/9-shippingAddress`. `origin/develop`의 #13 머지 `611cb20`을 반영했다. 등록·목록·수정·삭제, JWT 본인 확인, Swagger, API CSV는 유지했다. 오류 코드와 기본 배송지 정책은 바꾸지 않았다.
- 빈 스키마용 `member-init.sql`에 `shipping_address`를 넣었다. 이미 초기화한 스키마용 `docs/sql/shipping-address.sql`은 그 테이블만 추가한다. `member_boot_check`에는 후자만 적용했고 회원 1건과 약관 4건은 그대로다. 빈 `member_pr_check`에는 초기 SQL을 한 번 적용해 테이블 7개와 약관 4건을 확인했다.
- 같은 복사 계정으로 Tomcat `55099`에서 등록 201, 목록 200, 수정 200, 삭제 204, 목록 제외, 미인증 401/4103, 타인 403/4300, 기본 삭제 400/4014와 거절 후 값 유지를 확인했다. 확인 후 복사 스키마는 삭제했다. `member_boot_check`의 빈 배송지 테이블은 남겼다. 가입·SMTP·Eureka는 반복하지 않았다.
- standalone 인가 테스트가 배송지 저장소 없이 목록을 보게 `EmailLoginAccessTest`에 저장소 대역을 넣었다. `./gradlew test` 72건 통과, 실패 0, 건너뜀 0.

## 2026-12-03

- 이슈 #9, PR #11, `feature/9-shippingAddress`. 등록·수정·삭제는 본인 확인 뒤 첫 조회로 회원 행을 `FOR UPDATE`로 잠근다. 그 다음에 배송지와 기본 배송지를 읽는다. 목록 조회는 잠그지 않는다.
- 토큰과 경로가 같아도 회원 행이 없으면 배송지 API는 `BusinessException` `404`/`4200`이다. 404 대역은 합의 전 제안이라 공유 CSV에는 넣지 않았다. 없는 배송지 `400`/`4000`과 기본 해제 `400`/`4015`는 유지했다. 프로필 조회의 회원 부재는 번호 없는 서버 오류 그대로다.
- 격리 컨테이너 MySQL 8.0.46 `127.0.0.1:13316`의 빈 `member_addr_lock`에 `member-init.sql`을 한 번 적용했다. 테이블 7개, 약관 4건, 프로시저 없음. `./gradlew test` 80건 통과, 실패 0, 건너뜀 0. 배송지 로컬 MySQL 7건 통과, 실패 0, 건너뜀 0. PATCH와 DELETE는 회원 행 잠금 대기 1, DELETE `204`, PATCH `400`/`4000`, `deleted_at` 유지, 목록 0건. 기본 배송지 POST 두 건은 잠금 대기 1, 둘 다 `201`, 활성 행 2건, 활성 기본 1건. 확인 후 컨테이너는 삭제했다. `bootRun`은 반복하지 않았다.
- `localMysqlTest` 절차에 로컬 전용 계정의 `performance_schema.data_locks` `SELECT`를 적었다. 기존 `user-signup-mysql` `127.0.0.1:13306`의 `member_boot_check`에서 그 스키마 CRUD와 이 `SELECT`만 가진 계정으로 `AddressOverlapLocalMysqlTest` 2건이 통과했다. 픽스처만 지우고 계정은 삭제했다. `member` 회원 6건과 기존 회원 1건은 그대로다. 배송지 로직과 Dev·Prod 권한은 바꾸지 않았다.

## 2026-12-03

- 이슈 #14, 브랜치 `feature/14-hs256AccessToken`. 액세스 토큰 발급과 Spring Security 검증을 HS256으로 바꿨다. 비밀값은 `JWT_SECRET_BASE64`다. Base64가 아니거나 디코딩 결과가 32바이트보다 짧으면 원문 없이 기동하지 않는다. 로그인 URL, Bearer, 본문 userId, sub, issuer, audience, TTL은 유지했다. RSA 발급 클래스와 PEM 파서는 제거했다. `gradle.yml` 활성 실행, Gateway, 배포 Secret, 개인 `.env`는 수정하지 않았다.
- `./gradlew test` 85건 통과, 실패 0, 건너뜀 0. 로그인 200과 기존 본문, HS256 Bearer로 본인 조회와 배송지, 미인증 401/4103, 타인 403/4300, 만료 4104, 다른 키와 RS256 4105를 확인했다. 비밀값이 없거나 예전 RSA 환경변수만 있으면 보호 API는 401이다.
- 기존 `user-signup-mysql` `127.0.0.1:13306`의 `member_boot_check`를 다시 시작했다. 새 컨테이너는 만들지 않았고 SQL은 다시 적용하지 않았다. 로그인 로컬 MySQL 2건과 배송지 로컬 MySQL 5건이 통과했다. `protectedResourcesRejectAnonymousOtherMembersAndAdmin`은 프로필 PATCH 뒤 닉네임이 `changed`로 남아 실패했다. 이 기대는 이번 HS256 변경과 무관하다. 픽스처는 삭제 후 0건이다.
- 같은 DB로 `bootRun` Tomcat `55408`. Swagger UI가 열렸고 약관 200, 4건이다. 임시 회원 로그인 200, 본문에 토큰 없음, 헤더 alg는 HS256, 본인 조회 200, 배송지 빈 목록 200, 미인증 401/4103, 타인 403/4300, 다른 키와 RS256은 401/4105. 임시 회원은 삭제했다. 개인 `.env`에는 RSA 값만 있고 `JWT_SECRET_BASE64`는 넣지 않았다. 이번 실행만 프로세스 환경변수로 넘겼다. 확인 후 앱과 기존 MySQL 컨테이너는 멈췄다. Dev·Prod의 HS256 Secret 전달은 아직 없다.

## 2026-12-03

- 이슈 #14, PR #15, `feature/14-hs256AccessToken`. 로컬 MySQL 본인 프로필 PATCH `200` 뒤 GET 닉네임 기대를 `changed`로 고쳤다. 미인증 `401`/`4103`과 타인 `403`/`4300`은 유지했다.
- 주석인 Deploy-Dev만 Dev Secret `JWT_SECRET_BASE64`를 컨테이너 `JWT_SECRET_BASE64`로 검사하고 전달하게 바꿨다. job은 켜지 않았다. issuer, audience, TTL은 유지했다. 활성 Deploy-Prod는 RSA 키 검사를 그대로 뒀다. `main` 머지 배포 계약이고 Prod Secret은 만들지 않아서다. 적용할 diff와 배포 담당자 요청은 README에 남겼다.
- 기존 `user-signup-mysql` `127.0.0.1:13306`의 `member_boot_check`를 재사용했다. 새 컨테이너와 SQL 재적용은 없다. `protectedResourcesRejectAnonymousOtherMembersAndAdmin` 1건 통과. `./gradlew test` 85건 통과, 실패 0, 건너뜀 0. `loginWithStoredHashReadsOwnProfile` 1건 통과. 로그인 200, 헤더 alg HS256, 본인 조회 200. 픽스처 0건. 확인 후 컨테이너는 멈췄다.
- 프론트 HS256 대응과 종단 간 로그인은 팀 연동 확인이다. 프론트와 Gateway 저장소는 수정하지 않았다. Dev 잡 활성화, Secret 변경, 배포, 머지는 하지 않았다.

## 2026-12-03

- 이슈 #14, PR #15. 활성 Deploy-Prod가 Prod Secret `JWT_SECRET_BASE64_PROD`를 컨테이너 `JWT_SECRET_BASE64`로 읽게 바꿨다. job 환경변수, SSH `envs`, 필수값 검사, `docker run -e` 네 곳이다. 검사는 `docker rm`보다 먼저다. issuer, audience, TTL은 유지했다. 주석인 Deploy-Dev의 `JWT_SECRET_BASE64` 매핑은 그대로 두고 켜지 않았다.
- 비어 있지 않은 HS256 비밀값은 issuer, audience 없이 기동 때 형식과 32바이트를 검사한다. 빈 값은 기동을 막지 않는다. `EmailLoginNotConnectedTest`는 비밀값을 빈 문자열로 고정한다.
- `./gradlew test` 89건 통과, 실패 0, 건너뜀 0. 기존 `user-signup-mysql` `127.0.0.1:13306`의 `member_boot_check`에서 `loginWithStoredHashReadsOwnProfile` 1건 통과. 로그인 200, HS256 Bearer, 본인 조회 200. 새 컨테이너는 없다. 확인 후 기존 컨테이너는 멈췄다. Secret 등록, Dev·Prod 배포, Gateway 경유 호출, `bootRun` 반복, 머지는 하지 않았다.

## 2026-12-03

- 이슈 #14, PR #15. 활성 Deploy-Prod가 기존 컨테이너를 지우기 전에 `JWT_SECRET_BASE64`를 `Hs256Secret`과 같이 검사한다. 공백과 디코딩 실패는 길이 검사 전에 멈추고, 디코딩 결과가 32바이트보다 짧아도 멈춘다. 로그에는 키 원문과 디코딩 결과를 남기지 않는다. 주석인 Deploy-Dev는 그대로다.
- 로컬 bash와 mawk 1.3.4에서 임시 값만 확인했다. 빈 키, 잘못된 Base64, 디코딩에 실패하는 긴 문자열, 31바이트 키는 `docker rm`·`docker run`에 도달하지 않았다. 32바이트 키는 검사를 통과했다. 운영 Secret과 운영 컨테이너는 쓰지 않았다. 프론트 HS256 대응, 실제 운영 Secret 등록과 배포 검증, Dev 잡 활성화, Gateway 수정, 배포, 머지는 하지 않았다.

## 2026-12-03

- 이슈 #14, PR #15. `LoginJwtSecretStartupTest` 공통 runner가 `JWT_ISSUER`, `JWT_AUDIENCE`, `JWT_ACCESS_TOKEN_TTL`을 빈 값으로 고정한다. 각 테스트는 필요한 값만 덮어쓴다. 앱, 프론트, Gateway, 배포 설정은 바꾸지 않았다.
- 프로세스 환경변수 `JWT_ISSUER=http://process-env.test`, `JWT_AUDIENCE=process-env-audience`로 이 클래스 6건을 다시 실행했다. 통과 6, 실패 0, 건너뜀 0. `.env`와 사용자·시스템 환경변수는 바꾸지 않았고 실행 뒤 프로세스 값은 지웠다.
- 배포 전 확인은 로컬 결과와 구분한다. 팀 `backend-user`에 Secret 이름 `JWT_SECRET_BASE64_PROD`는 있다. 값은 읽지 않았다. 프론트 로그인 후 Gateway 경유 본인 조회 200은 실행하지 않았다.

## 2026-12-04

- 이슈 #20, PR #21, `feature/20-enableDevDeploy`. `requireMemberUuid`는 기존 인증 UUID가 있어도 `X-Internal-Token`이 있으면 `sub`와 비교한다. 헤더가 없으면 그 UUID를 그대로 반환한다. 불일치와 검증 실패는 `401`/`4105`다.
- 공유 Dev `Deploy-Dev`만 GitHub Secret `GATEWAY_INTERNAL_TOKEN_SECRET`을 회원 서비스 컨테이너의 같은 환경변수로 넣는다. 빈 값이면 `docker rm` 전에 실패한다. CI-CD 조건, 러너, `Deploy-Prod`는 그대로다. 비밀값 원문은 문서와 로그에 없다.
- Gateway와 맞출 항목은 `docs/email-login-access.md`에 적었다. Secret 등록, 배포, Gateway 저장소 수정, 머지는 하지 않았다.
- `CurrentMemberGatewayTokenTest` 10건, `UserServiceAccessTest` 5건 통과. 실패 0, 건너뜀 0. 공유 Dev 배포와 Gateway 경유 호출은 하지 않았다.

## 2026-12-06

- 이슈 #31, 브랜치 `feature/31-googleSocialAuth`, 기준 `origin/develop` `c83f38d`. 커밋, 푸시, PR, 머지, 배포는 하지 않았다. #26, #28, #30은 합치지 않았다.
- Google 소셜 로그인과 가입은 `POST /api/v1/auth/social/login`, `POST /api/v1/auth/social/signup`다. idToken의 서명, 발급자, audience, 만료를 검증하고 `sub`만 연결 키로 쓴다. `GOOGLE_CLIENT_ID`가 없어도 앱과 이메일 가입·로그인은 기동하고, Google 요청은 성공으로 처리하지 않는다. Client Secret과 OAuth JSON은 쓰지 않는다.
- 연결이 없으면 `401`/`4106`이고 본문에 `email`, `emailInputRequired`가 있다. 액세스 토큰은 주지 않는다. Google `email_verified`만으로 ReSpark 이메일 인증을 생략하지 않는다. 저장 이메일은 `SOCIAL_SIGNUP` 증표가 확인한 주소다. `SIGNUP` 증표와 바꾸지 못한다. 같은 이메일의 기존 회원은 `409`/`4009`이고 자동 연결하지 않는다.
- 빈 DB는 `docs/sql/member-init.sql`. 기존 로컬 DB는 `docs/sql/member-social-account.sql`만 적용한다. `docs/ReSpark.sql`은 다시 쓰지 않았다. 공유 Dev·Prod에는 적용하지 않았다.
- `./gradlew test` 114건 통과, 실패 0, 건너뜀 0. 격리 MySQL `127.0.0.1:13336` 스키마 `member_google_auth`에서 `./gradlew localMysqlTest` 51건 통과, 실패 0, 건너뜀 0. 이메일 가입·로그인 회귀와 Google 가입 후 재로그인, 같은 `member_uuid`, 소셜 1건, 비밀번호 행 0건, 재시도 `409`/`4017`, 잘못된 토큰 `401`/`4107`, 중복 이메일 `409`/`4009`, 이메일 불일치 `400`/`4016`, 정지 `401`/`4101`, 탈퇴 `401`/`4102`를 포함한다. 발송은 테스트 더블이다.
- 같은 포트의 `bootRun`에서 잘못된 idToken 로그인 `401`/`4107`, `Authorization` 없음. 직접 호출이고 Gateway 경유가 아니다. 기존 로컬 3306, Mailpit, 공유 DB는 쓰지 않았다. 확인 후 격리 컨테이너는 제거했다.
- 미실행: 실제 Google 브라우저 로그인, Gmail SMTP 실발송, Gateway `main` 경유 호출. Gateway `isPublicPost`에는 소셜 두 POST가 없다. 프론트 PR #90은 수정하지 않았다.

- 이슈 #25, 브랜치 `feature/25-passwordReset`. `origin/develop` `b6af8f3`에서 시작했다. `feature/20-enableDevDeploy` `c54e9d0`은 작업 트리가 깨끗해서 그대로 뒀다.
- 비밀번호 재설정은 로그인 없이 `PASSWORD_RESET` 증표로 해시를 바꾸고 증표를 한 번 소비한다. 변경은 로그인, 현재 비밀번호, `PASSWORD_CHANGE` 증표가 모두 있어야 한다. 틀린 증표와 틀린 현재 비밀번호는 저장하지 않는다. `WITHDRAW` 발송·확인도 같은 증표를 준다. 탈퇴 API 소비는 다음 작업이다.
- 스키마 변경은 없다. `gradle.yml`, 공유 DB, 배포는 수정하지 않았다.
- `./gradlew test` 93건 통과, 실패 0, 건너뜀 0. 잘못된 증표는 이전 비밀번호가 유지되고, 성공 뒤에는 이전 비밀번호 로그인 실패·새 비밀번호 성공을 단위 테스트로 확인했다.
- 로컬 MySQL은 `127.0.0.1:3306`과 `13306`이 닫혀 있고 Docker 데몬과 `.env`가 없어 `PasswordResetLocalMysqlTest`는 실행하지 않았다.

## 2026-12-07

- 이슈 #31, `feature/31-googleSocialAuth`. 커밋, 푸시, PR, 머지, 배포는 하지 않았다.
- 검증된 Gmail과 `email_verified`가 참이고 `hd`가 있는 Workspace만 `401`/`4106`에서 `emailVerificationRequired=false`다. 그 주소는 인증번호 없이 idToken을 다시 검증해 저장한다. `email_verified`가 참이어도 Gmail이 아니고 `hd`가 없는 외부 이메일은 `emailVerificationRequired=true`이고 증표 없이 가입하지 않는다. 이메일이 없으면 입력이 필요하다.
- `4106` 본문에 `emailVerificationRequired`를 추가했다. 요청의 `verificationToken`은 자체 확인이 필요할 때만 필수다.

## 2026-12-07

- 이슈 #31. 브라우저에서 Google 가입과 재로그인을 했다. 커밋, 푸시, PR 생성, 머지, 배포, Mailpit, 데이터 삭제는 이 확인에서 하지 않았다. 토큰과 Secret은 적지 않는다.
- 브라우저: 화면에서 가입과 재로그인이 성공했다. 로그에는 Google 계정 둘이다. `351f5971-4c66-44be-99e9-4b7593b9a58b`는 가입 뒤 재로그인이 두 번 있고, `26407831-618c-4d58-95ba-71f8d0c8aff7`는 가입만 있다.
- Gateway: Next.js가 `http://localhost:8000`으로 호출했다. 회원 포트 직접 호출은 없다. Gateway 프로세스 로그에는 요청별 상태 줄이 없다. `351f5971-4c66-44be-99e9-4b7593b9a58b`는 `social/login` `401` 뒤 가입 화면, 이후 `social/signup` `201`, `social/login` `200`이다. 재로그인 둘은 가입 요청 없이 `social/login` `200`이다. `401` 본문의 `4106` 숫자는 접근 로그에 없고, 가입 화면은 그 코드일 때만 연다. `26407831-618c-4d58-95ba-71f8d0c8aff7`는 한 로그 안에서 `social/login` `401` → `social/signup` `201` → `social/login` `200`이다. 이 UUID의 재로그인은 없다.
- 보호 API: `351f5971-4c66-44be-99e9-4b7593b9a58b`의 `GET /api/v1/users/{userId}`와 배송지 목록이 Gateway 경유 `200`이다. 마지막 재로그인 뒤 본인 조회도 `200`이다. `26407831-618c-4d58-95ba-71f8d0c8aff7`의 회원 보호 API는 기록이 없어 미검증이다. 주문 화면 실패는 구매 서비스 연결 실패이고 회원 인증 결과가 아니다.
- DB: 격리 `member_google_browser`에 회원 2, 소셜 2, 비밀번호 0, 약관 동의 8, 약관 기준 4다. 두 회원 모두 `ACTIVE`, 이메일 확인 시각이 있고, 소셜은 `GOOGLE` 1건, 비밀번호 행은 0건이다. 가입 직후 화면 UUID와 재로그인 UUID `351f5971-4c66-44be-99e9-4b7593b9a58b`는 같다.
- 가입 화면 시간: 콜백 응답 이후 `social/login` `401`은 14ms다. 이메일이 포함된 가입 화면 응답은 3.1초이고, 그중 `GET /api/v1/terms`는 14ms다. 나머지 시간은 약관 HTML 주소를 병렬로 읽는 3초 제한에 걸린 것으로 본다. HTML 요청 자체는 로그에 없다. 사용자가 느낀 1.5초와 서버 기록 3.1초는 다르다. 재로그인 시간은 이 수치와 비교하지 않는다.
- Gmail 수신은 미실행이다. 두 회원 모두 Google 이메일이 확인된 상태라 `SOCIAL_SIGNUP` 인증번호 경로는 나오지 않았다.
- 약관 HTML 4건은 `cdn.respark.local` 이다. 목록 GET은 200이었고, HTML 주소는 HTTP 상태 없이 시간 초과했다.
- 이번 실행 `./gradlew test --offline`은 117건 통과, 실패 0, 건너뜀 0이다. DB를 쓰지 않는다. `localMysqlTest`는 격리 가입 데이터를 지키려고 다시 실행하지 않았다. 이전 `localMysqlTest` 51건은 `127.0.0.1:13336`의 `member_google_auth` 결과다.

## 2026-12-07

- 이슈 #33, `feature/33-devLoginBearer`. 별도 합의값이 없어 로컬 연동 값 `JWT_ISSUER=http://user-service.local`, `JWT_AUDIENCE=respark`, `JWT_ACCESS_TOKEN_TTL=PT1H`를 Dev 설정안으로 `application-dev.yml`에 둔다. 팀 확인이 필요하다. 워크플로에는 이 세 값을 넣지 않는다.
- SMTP `smtp.gmail.com`, `587`, `true`와 `MAIL_FROM` Secret 전달은 유지한다. `GATEWAY_INTERNAL_TOKEN_SECRET`은 저장소 Secret 목록에 없다. 회원 서비스와 Dev Gateway에 같은 값이 주입된 뒤에만 배포할 수 있고, 배포 전에 등록해야 한다. 키를 만들거나 Gateway 기본 키를 넣지 않는다.
- `./gradlew test`는 17개 스위트, 99건 통과, 실패 0이다. `DB_PASSWORD`가 없어 local MySQL 테스트는 실행되지 않았다. 격리 MySQL `127.0.0.1:33066`에서 issuer, audience, TTL을 프로세스 환경변수로 주지 않았고 dev 프로필이 그 값을 읽었다. 로그인 상태는 200이고 `Authorization`은 Bearer다. 토큰과 Secret은 출력하지 않았다. SMTP 구현은 `SmtpEmailSender`이고 실제 메일은 보내지 않았다. 확인용 테스트와 DB 컨테이너는 지웠다.
- Prod 파일과 공유 Dev 배포는 바꾸지 않았다. 머지와 배포는 하지 않는다.

## 2026-12-07

- 이슈 [#35](https://github.com/Spharos8th-SparkTeam/backend-user/issues/35), 브랜치 `feature/35-stripeConnectOnboarding`, worktree `C:\Users\G07\Downloads\user-repo-wt-stripe`. 기준은 `origin/develop` `67bf868`이다. #26과 다른 머지 worktree는 쓰지 않았다. 저장소에 `AGENTS.md`는 없다.
- 본인 인증으로 `POST /api/v1/users/{userId}/payout-account/onboarding-link`와 `GET /api/v1/users/{userId}/payout-account/status`를 추가했다. Stripe 계정 ID는 `member_stripe_account`에서만 읽고, 복귀만으로 `COMPLETE`가 되지 않는다. 매핑이 없으면 상태는 `UNREGISTERED`, 링크는 `404`/`4201`이다. 호출 실패는 `502`/`5020`이다. `4201`과 `5020`은 대역 합의 전 번호다. 기존 `/account`와 `payout_account`는 그대로다.
- SQL은 `docs/sql/member-stripe-account.sql`만 추가했다. 격리 MySQL `127.0.0.1:13348`의 `member_stripe`에 `member-init.sql`과 그 파일을 적용했다. 테이블 8개, 지정 회원 1명, 매핑 0건이다. 요청에 온 계정 ID가 `acct_` 값이 아니라 비워 두었고 Sandbox는 호출하지 않았다. `STRIPE_SECRET_KEY`는 비어 있다. 공유 Dev·Prod와 배포 설정은 바꾸지 않았다.
- 테스트 더블: `./gradlew test` 108건 통과, 실패 0, 건너뜀 0. 미인증 `401`/`4103`, 다른 회원 `403`/`4300`, 링크 발급, 같은 계정 재사용, 미완료 조회가 `INCOMPLETE`인 것을 확인했다. 격리 DB `stripeLocalTest` 1건 통과, 실패 0, 건너뜀 0. 회원당 하나와 계정 ID 중복이 거절됐다. standalone OpenAPI에 두 경로, Bearer, 응답 필드 `url`/`expiresAt`/`userId`/`registrationStatus`가 있다. 실제 Sandbox 결과는 없다.
- 푸시, PR, 머지, 배포는 하지 않았다.

## 2026-12-07

- 이슈 #35 Sandbox 확인. 기존 격리 MySQL `127.0.0.1:13348`의 `member_stripe`만 사용했다. 지정 회원 1명, 매핑 1건이다. `bootRun`은 `local`이고 Tomcat `53386`이다. 공유 DB, 푸시, 배포는 하지 않았다.
- 테스트 회원 로그인 200, Bearer 있음, 본인 `userId` 일치. 상태 API는 링크 발급 전에 `200`/`COMPLETE`다. 온보딩 링크 POST는 `201`이고 `url`, `expiresAt`이 있다. URL은 `https`의 `connect.stripe.com`이고 만료 시각은 미래다. 키, 비밀번호, Bearer, URL은 남기지 않았다.
- 첫 링크는 브라우저가 두 번 열어 갱신 주소로 갔다. `127.0.0.1:3000`은 연결이 거절됐다. 같은 회원으로 링크를 다시 발급해 한 번만 열었다. Stripe 테스트 화면은 전화번호 입력 단계다. 여기서 멈췄다.
- 복귀 URL 도착: 아니다. 브라우저는 `http://127.0.0.1:3000/mypage/accounts`가 아니라 갱신 주소 `http://127.0.0.1:3000/mypage/accounts?stripe=refresh`에서 `ERR_CONNECTION_REFUSED`다. 프런트 페이지는 열리지 않았고 마이페이지 자동 반영은 미검증이다.
- 상태 API 재조회: `200`, 본인 `userId` 일치, `registrationStatus`는 `COMPLETE`다. 링크 발급 전부터 `COMPLETE`였으므로 이번 화면 진행을 신규 인증 완료로 기록하지 않는다.

## 2026-12-07

- 이슈 #35. 프런트 `frontend-user`의 `/mypage/accounts`는 메뉴 문구만 있고 페이지와 상태 API 호출은 없다. `127.0.0.1:3000`은 원래 연결이 거절됐다. 커밋하지 않는 로컬 확인 페이지를 그 주소에 띄웠다. 정상 복귀와 `?stripe=refresh` 모두 200이고, 상태 API는 호출하지 않는다. 프런트 마이페이지 자동 반영은 미검증이다.
- 기존 Sandbox 연결 계정 2건은 상태 기준으로 `COMPLETE`다. Accounts v1 생성은 거절되어 v2 Express 계정을 새로 만들었다. 격리 DB `member_stripe`의 지정 회원 매핑만 그 계정으로 바꿨다. 공유 DB와 배포는 건드리지 않았다.
- 링크 발급 전 상태 API는 `200`, 본인 `userId` 일치, `INCOMPLETE`다. 이어서 온보딩 링크 POST는 `201`이고 `url`, `expiresAt`이 있다. 주소는 `https`의 `connect.stripe.com`이고 만료 시각은 미래다. 링크는 curl이나 미리보기로 열지 않고 브라우저에서 한 번만 열었다. Stripe 테스트 화면은 전화번호 입력 단계다. 여기서 멈췄다.
- 복귀 경로와 복귀 후 상태 API는 아직이다.
- 한국어 선택 직후 로컬 확인 페이지에 도착했다. 경로는 정상 복귀가 아니고 `?stripe=refresh`다. 같은 시각 갱신 주소 도착이 두 번 기록됐다. 상태 API는 `200`, 본인 `userId` 일치, `INCOMPLETE`다. 매핑은 바꾸지 않았다.
- 같은 회원으로 링크를 다시 발급했다. POST는 `201`이고 `url`, `expiresAt`이 있다. 주소는 `https`의 `connect.stripe.com`이고 만료 시각은 미래다. curl이나 미리보기 없이 브라우저에서 한 번만 열었다. 화면 언어는 한국어이고 전화번호 입력 단계다. 여기서 멈췄다.
- 온보딩 후 로컬 확인 페이지 도착은 정상 복귀다. `17:17`에 `kind=return`, 경로는 `/mypage/accounts`이고 `?stripe=refresh`가 아니다. 새 계정과 링크는 만들지 않았다. 같은 지정 회원의 기존 매핑으로 상태 API는 `200`, 본인 `userId` 일치, `COMPLETE`다. 직전 조회는 `INCOMPLETE`였다.
- 같은 계정의 Stripe 조회는 `200`이다. `details_submitted`, `payouts_enabled`, `charges_enabled`는 모두 true다. `currently_due`, `past_due`, `pending_verification`, `eventually_due`, `future_requirements`는 0건이고 `disabled_reason`과 요구사항 오류는 없다. 계좌번호와 신원정보 원문은 남기지 않았다. 프런트 마이페이지 자동 반영은 미검증이다.

## 2026-12-07

- 이슈 #35 문서와 Swagger를 코드에 맞췄다. 회원 없음은 `404`/`4200`, 링크의 매핑 없음은 `404`/`4201`, Stripe 실패는 `502`/`5020`, 상태의 매핑 없음은 `200`/`UNREGISTERED`다. `4201`은 배송지가 쓰는 `4200`의 다음 번호다. `5020`은 기존 코드에 없는 502 대역의 번호다. 둘 다 기존 코드 값과 겹치지 않는다. 404 대역과 502 대역은 팀 합의 전이다.
- 이번 재실행은 Sandbox를 호출하지 않았다. 위에 적은 Sandbox 확인과 별개다. `./gradlew test`는 19개 스위트, 109건 통과, 실패 0, 건너뜀 0이다. 회원 없음 `404`/`4200`을 포함한다. `stripeLocalTest`는 1건 통과, 실패 0, 건너뜀 0이다. 격리 MySQL만 쓰고 Stripe는 더블이다.
- 배포 워크플로와 Secret 등록은 바꾸지 않았다. 푸시, PR, 머지, 배포는 하지 않는다.

## 2026-12-08

- 이슈 #35, `feature/35-stripeConnectOnboarding`. 상태 200 예시에 `UNREGISTERED`, `INCOMPLETE`, `COMPLETE`를 넣고 링크 201 예시에 `url`, `expiresAt`을 넣었다. CSV의 예시 값과 같다. 워크플로와 SQL 파일은 바꾸지 않았다.
- 적용 순서는 기존 DB에 `docs/sql/member-stripe-account.sql`만 추가한 뒤 앱을 배포한다. `member-init.sql`은 다시 적용하지 않는다.
- 공유 Dev 배포 선행조건은 그 SQL, Stripe 비밀키·복귀·갱신 주소, 테스트 회원 매핑이다. 신규 계정 자동 생성과 마이페이지 연동은 후속이다.
- Sandbox 정상 복귀와 `INCOMPLETE` → `COMPLETE`는 2026-12-07 기록이다. 이번 예시 수정으로 테스트와 Sandbox는 다시 실행하지 않았다.

## 2026-12-07

- 이슈 #25, PR #26, `feature/25-passwordReset`. 원격 head `f0cc064`에서 시작했다. 가입·재설정·변경의 새 비밀번호에 같은 10~20자·3종류 규칙을 적용한다. 맞지 않으면 해시 전에 `400`/`4013`이다. 72바이트 초과는 `400`/`4011`이다. 로그인과 변경의 현재 비밀번호는 이 규칙으로 거절하지 않는다.
- 스키마, `gradle.yml`, `application-dev.yml`, 공유 DB, 배포는 수정하지 않았다. 푸시와 PR 머지는 하지 않았다.
- `./gradlew.bat test --offline` 18개 스위트, 105건 통과, 실패 0, 건너뜀 0. DB를 쓰지 않는다.
- 격리 MySQL 8.0.46 `127.0.0.1:33077`의 빈 `member_pr26_policy`에 `member-init.sql`을 한 번 적용했다. 테이블 7개, 약관 4건. `PasswordResetLocalMysqlTest` 1건 통과. 규칙에 맞지 않는 새 비밀번호는 `400`/`4013`이고 증표는 남는다. 그 뒤 재설정·변경은 204이고, 이전 비밀번호 로그인은 `401`/`4100`, 새 비밀번호 로그인은 200, 같은 증표 재사용은 `400`/`4006`이다. 확인 후 컨테이너는 지웠다.

## 2026-12-08

- 이슈 #27, PR #28, `feature/27-memberWithdraw`. `origin/develop`의 #26 머지 `ba39e43`을 일반 merge했다. Gateway 내부 토큰 검증과 탈퇴 회원 차단을 둘 다 남겼다. 비밀번호 재설정 변경은 develop과 같아 이 diff에 다시 넣지 않았다.
- `DELETE /api/v1/users/{userId}`는 본인 Bearer, `currentPassword`, `WITHDRAW` 확인 200의 `verificationToken`이 필요하다. 성공 204는 `WITHDRAWN`과 `withdrawn_at`만 저장하고 증표를 한 번 소비한다.
- `./gradlew.bat test`는 DB 없이 20개 스위트, 111건 통과, 실패 0, 건너뜀 0이다. `local-mysql` 태그는 이 태스크에서 빠진다.
- 격리 MySQL 8.0.46 `127.0.0.1:33078`의 빈 `member_pr28`에 `member-init.sql`을 한 번 적용했다. 테이블 7개, 약관 4건. `WithdrawLocalMysqlTest` 1건 통과. `SIGNUP`과 `PASSWORD_RESET` 증표는 `400`/`4004`이고 탈퇴하지 않는다. 틀린 현재 비밀번호는 `401`/`4100`이고 증표는 남는다. 성공 `204` 뒤 `status`는 `WITHDRAWN`이고 `withdrawn_at`이 있으며 증표는 소비된다. 탈퇴 전 토큰의 본인 조회는 `401`/`4102`다. 확인 후 행은 0건이고 컨테이너는 지웠다.
- 공유 DB, Gateway, Secret, 워크플로, 배포, 머지는 하지 않았다.

## 2026-12-08

- 이슈 #37, `feature/37-publicProfile`. `origin/develop` `33364e2`에서 시작했다. `GET /api/v1/users/{userId}/public-profile`은 로그인과 본문 없이 ACTIVE 회원의 `userId`, `nickname`, `profileImageKey`만 반환한다. 사진이 없으면 null이다. 없는 회원, 정지, 탈퇴는 같은 `404`/`4200`이다.
- 본인 조회, 수정, 탈퇴의 인증은 그대로다. 스키마와 Secret은 바꾸지 않았다.
- `./gradlew.bat test`는 DB 없이 20개 스위트, 116건 통과, 실패 0, 건너뜀 0이다. `git diff --check`는 통과했다.
- Gateway `127.0.0.1:8000`, 회원 앱, Eureka는 떠 있지 않아 Gateway 경유 비교는 하지 않았다. 기존 `user-signup-mysql` `127.0.0.1:13306`은 시작하거나 바꾸지 않았다.

- 이슈 #35, `feature/35-stripeConnectOnboarding`. `origin/develop` `8bcc0bf`(#40 포함)를 일반 merge했다. 정산 온보딩만 남기고 Google 소셜 구현은 넣지 않았다. 비밀번호 재설정과 탈퇴 동작은 develop과 같다.
- `./gradlew.bat test --offline`는 22개 스위트, 123건 통과, 실패 0, 건너뜀 0이다. `local-mysql`은 기존 로컬 DB를 바꾸지 않으려고 실행하지 않았다. `git diff --check`는 충돌 표시와 공백 오류가 없다.
- 푸시, PR 머지, 배포는 하지 않았다.

## 2026-12-09

- 이슈 #35, PR #36, `feature/35-stripeConnectOnboarding`. `GET /internal/api/v1/users/{userId}/payout-account`를 추가했다. `X-Service-Token`만 받고 브라우저 Bearer와 `requireOwnUser`는 쓰지 않는다. 매핑이 없으면 Stripe를 호출하지 않고 `UNREGISTERED`, `stripeAccountId` null이다. 있으면 기존과 같은 Stripe `GET /v1/accounts/{id}`로 `COMPLETE`/`INCOMPLETE`를 계산하고 `acct_`를 응답에 넣는다. `holderName`, `bankName`, `last4`는 그 응답에만 있고 DB와 SQL은 그대로다. 본인 상태 API 응답에는 `acct_`를 넣지 않는다.
- 워크플로, Secret 등록, Gateway, SQL 파일은 바꾸지 않았다. `INTERNAL_SERVICE_TOKEN`이 없으면 앱은 기동하고 이 조회만 `401`/`4106`이다.
- `./gradlew.bat test --offline`는 22개 스위트, 129건 통과, 실패 0, 건너뜀 0이다. `local-mysql`은 실행하지 않았다. Sandbox는 호출하지 않았다.
- 같은 이슈에서 `X-Service-Token`, `INTERNAL_SERVICE_TOKEN`, 서비스 인증 필터와 `401`/`4106`을 뺐다. 조회는 `GET /api/v1/users/{userId}/payout-account`이고 주소 API와 같이 Bearer와 `requireOwnUser`로 연다. Gateway의 `X-Internal-Token`은 기존 `CurrentMember` 검증을 그대로 쓴다. 구글 소셜의 `4106`은 이 브랜치에 없다.
- `./gradlew.bat test --offline`는 129건 통과, 실패 0, 건너뜀 0이다. `local-mysql`은 실행하지 않았다. 푸시만 하고 머지하지 않았다.

## 2026-12-09

- 이슈 #35, PR #36, `feature/35-stripeConnectOnboarding`. 정산 계좌는 Stripe 호스팅 온보딩으로만 받고, 복귀 뒤 `sync`가 `ba_`를 upsert한다. 완료 계정에 `account_onboarding`을 다시 발급하지 않는다. 매핑이 없으면 `ONBOARD`가 Express 계정을 만든다. 서비스 토큰과 계좌번호 저장은 없다.
- `./gradlew.bat test --offline`는 22개 스위트, 130건 통과, 실패 0, 건너뜀 0이다. `stripe-local`과 Sandbox는 실행하지 않았다. 공유 Dev SQL은 실행하지 않았다.

## 2026-12-09

- 이슈 #35, PR #36, `feature/35-stripeConnectOnboarding`. `POST`/`GET /api/v1/users/{userId}/account`는 본문을 받아도 요약 테이블과 Stripe를 건드리지 않고 `410`/`4018`이다. 성공 `201`과 `accountId`는 없다. 연동은 `payout-account`와 `payout-accounts`만이다.
- `./gradlew.bat test --offline`는 22개 스위트, 131건 통과, 실패 0, 건너뜀 0이다. `stripe-local`과 Sandbox는 실행하지 않았다. 공유 Dev SQL은 실행하지 않았다.

## 2026-12-09

- 이슈 #31, PR #32, `feature/31-googleSocialAuth`. 소셜 전용 탈퇴는 WITHDRAW 증표와 Google idToken 재인증이다. 이메일 회원은 currentPassword를 유지한다. 소셜 전용 회원은 비밀번호 재설정·변경 대상이 아니고 401/4100이다.
- Google 인증서 조회 실패는 503/5030이다. 서명·만료·issuer·audience 등 토큰 검증 실패는 401/4107이다.
- `docs/sql/member-social-account.sql`의 이메일 용도 CHECK는 테이블마다 ALTER 한 번이다. 제약이 있으면 DROP+ADD, 없으면 ADD만 한다. `member-init.sql`은 CREATE에 이미 SOCIAL_SIGNUP이 있어 바꾸지 않았다. 이미 적용된 공유 Dev는 재실행이 필요 없다. 미적용이거나 DROP 뒤 ADD가 실패한 환경용 패치다.
- `./gradlew.bat test --offline` 23개 스위트, 139건 통과, 실패 0, 건너뜀 0. DB를 쓰지 않는다. `local-mysql`은 이 태스크에서 빠진다. PR 코멘트와 머지는 하지 않았다.

## 2026-12-09

- 이슈 #31, PR #32, `feature/31-googleSocialAuth`. 소셜 전용 탈퇴는 WITHDRAW 증표와 Google idToken 재인증이다. 이메일 회원은 currentPassword를 유지한다. 소셜 전용 회원은 비밀번호 재설정·변경 대상이 아니고 401/4100이다.
- Google 인증서 조회 실패는 503/5030이다. 서명·만료·issuer·audience 등 토큰 검증 실패는 401/4107이다.
- `docs/sql/member-social-account.sql`의 이메일 용도 CHECK는 테이블마다 ALTER 한 번이다. 제약이 있으면 DROP+ADD, 없으면 ADD만 한다. `member-init.sql`은 CREATE에 이미 SOCIAL_SIGNUP이 있어 바꾸지 않았다. 이미 적용된 공유 Dev는 재실행이 필요 없다. 미적용이거나 DROP 뒤 ADD가 실패한 환경용 패치다.
- `./gradlew.bat test --offline` 23개 스위트, 139건 통과, 실패 0, 건너뜀 0. DB를 쓰지 않는다. `local-mysql`은 이 태스크에서 빠진다. PR 코멘트와 머지는 하지 않았다.

## 2026-12-09

- 이슈 #41, `feature/41-usShippingAddress`. 배송지에 `city`, `admin_area`, `country`를 두고 `address_detail`은 NULL이다. 통관번호는 없다. country는 영문 2자를 대문자로 저장하고 US만 받지 않는다.
- 빈 스키마 정의는 `member-init.sql`, `shipping-address.sql`, `ReSpark.sql`의 `shipping_address`만 고쳤다. 기존 테이블은 `docs/sql/shipping-address-region.sql`이다. 행이 있으면 NOT NULL 추가 전에 멈추고 값을 채우지 않는다. `member-init.sql`은 다시 실행하지 않는다. 워크플로, 공유 DB, SQL 실행은 없다.
- `./gradlew.bat test --offline` 23개 스위트, 142건 통과, 실패 0, 건너뜀 0. DB를 쓰지 않는다. `localMysqlTest`와 공유 DB는 실행하지 않았다.

## 2026-12-09

- 이슈 #35, PR #36, `feature/35-stripeConnectOnboarding`. `origin/develop` `6f00d76`(PR #32 Google 소셜)을 일반 merge했다. 리베이스와 force push는 하지 않았다.
- 소셜 로그인·가입, 소셜 전용 탈퇴의 idToken 검증, JWKS `503`/`5030`, 잘못된 idToken `401`/`4107`, `member-social-account.sql`, develop의 `member-init.sql`, `GOOGLE_CLIENT_ID` 전달을 유지했다. 정산 온보딩·sync·목록과 `410`/`4018`, `member-stripe-account.sql`을 유지했다. `X-Service-Token`과 snapshot API는 없다.
- `ErrorCode`는 소셜 코드와 정산 코드를 같이 둔다. 정산 링크 거절은 `409`/`4019`, 미인증 기본 지정은 `409`/`4020`이다. 소셜 `400`/`4016`과 `409`/`4017`은 그대로다.
- `application-dev.yml`에 Stripe placeholder를 넣었다. 값이 없어도 기동하고 온보딩 호출만 실패한다. `Deploy-Dev`만 그 환경변수를 넘긴다. 필수 시크릿 목록에는 넣지 않는다. `application-prod.yml`과 `Deploy-Prod`는 바꾸지 않았다.
- `./gradlew.bat test --offline` 25개 스위트, 157건 통과, 실패 0, 건너뜀 0. `localMysqlTest`와 공유 Dev DB는 실행하지 않았다. 배포와 머지는 하지 않았다.

## 2026-12-09

- 이슈 #35, PR #36, `feature/35-stripeConnectOnboarding`. 정산 링크 거절을 `409`/`4019`, 미인증 계좌의 기본 지정을 `409`/`4020`으로 옮겼다. 소셜 `400`/`4016`과 `409`/`4017`은 그대로다.
- `./gradlew.bat test --offline` 25개 스위트, 157건 통과, 실패 0, 건너뜀 0. `localMysqlTest`와 공유 Dev DB는 실행하지 않았다.

## 2026-12-10

- 이슈 #35, PR #36, `feature/35-stripeConnectOnboarding`. 복귀 sync는 `GET /v1/accounts/{acct}/external_accounts`의 `ba_`를 `member_payout_account`에 저장한다. `Stripe-Version`은 `2026-11-18.preview`다. 계정 생성, 링크, 계정 상태 조회는 v2를 유지한다. `external_account_id`는 `ba_`, `last4`는 끝 4자리, `bank_code`는 20자 이하 `routing_number`다.
- 외부 계좌 status `new`이고 수취 capability가 `active`이며 현재 제출분이 없으면 `VERIFIED`다. `verification_failed`와 `errored`는 `FAILED`다. `tokenized_account_number_deactivated`와 그 외 미완료는 `PENDING`이다. `verified`, `validated` 문자열은 저장하지 않는다. 기본은 `default_for_currency`가 참인 `VERIFIED`이고, 없으면 첫 `VERIFIED`다. 목록 실패나 `ba_`가 없으면 행을 만들지 않고 `502`/`5020`이다.
- `DELETE /api/v1/users/{userId}/payout-accounts/{accountId}`는 본인만 호출한다. Stripe `DELETE /v1/accounts/{acct}/external_accounts/{ba}`가 성공한 뒤에만 소프트 삭제한다. Stripe가 거절하면 로컬 행은 유지하고 `502`/`5020`이다. 구매·배송 계좌 선택 API, `X-Service-Token`, snapshot, 웹훅은 없다. 레거시 `/account`의 `410`/`4018`은 유지한다.
- `./gradlew.bat test --offline` 25개 스위트, 167건 통과, 실패 0, 건너뜀 0. `stripeLocalTest`는 실행하지 않았다. 공유 Dev DB와 SQL은 실행하지 않았다. 승인, 머지, 리뷰 요청, force push는 하지 않았다.

## 2026-12-10

- 이슈 #41, `feature/41-usShippingAddress`. `origin/feature/35-stripeConnectOnboarding` `cee8c28`을 일반 merge했다. 리베이스는 하지 않았다.
- `member-init.sql`에 배송지 `city`, `admin_area`, `country`, nullable `address_detail`과 정산 테이블 `member_stripe_account`, `member_payout_account`를 같이 남겼다. 배송지 API 테스트와 정산 API 테스트도 남겼다.
- `./gradlew.bat test --offline` 25개 스위트, 170건 통과, 실패 0, 건너뜀 0. `stripeLocalTest`는 실행하지 않았다. 공유 Dev DB와 SQL은 실행하지 않았다. 이 브랜치에만 일반 push하고, PR 본문 갱신, 승인, 머지, 리뷰 요청, force push는 하지 않았다.

## 2026-12-10

- 이슈 #41, PR #42, `feature/41-usShippingAddress`. 코드와 테스트는 그대로 두고 PR 제목·본문과 이슈 #41 본문만 고쳤다.
- PR #42는 배송지와 Stripe 온보딩을 같이 적는다. Closes #41을 유지하고 Closes #35를 추가했다. PR #36은 머지하지 않으며 온보딩 커밋 `cee8c28`과 머지 커밋 `9cee644`가 이 브랜치에 있다.
- 테스트 표기는 `./gradlew.bat test --offline` 25개 스위트, 170건 통과다. 다시 실행하지 않았다. 공유 Dev SQL은 `docs/sql/member-stripe-account.sql`과 `docs/sql/shipping-address-region.sql`이다. `member-init.sql`은 다시 실행하지 않는다. `shipping_address`에 행이 있으면 배송지 SQL은 멈춘다. 두 파일을 적용하기 전에 #42를 머지하면 `ddl-auto: validate` 때문에 회원 서비스가 기동하지 못한다.
- 이슈 #35는 닫지 않았고 체크박스는 완료로 바꾸지 않았다. 공유 Dev DB와 SQL은 실행하지 않았다.

## 2026-12-10

- 이슈 #41, PR #42, `feature/41-usShippingAddress`. 신규 연결 계정은 `dashboard` `none`이고 `fees_collector`와 `losses_collector`는 `application`이다. 생성 키는 `payout-acct-none-{회원}`이다.
- 빈 은행 목록의 소프트 삭제, Stripe 삭제 `404`의 소프트 삭제, `ba_` 없는 목록의 `502`/`5020`은 유지했다. `docs/sql/member-schema.sql`의 `shipping_address`에 `city`, `admin_area`, `country`와 nullable `address_detail`을 맞췄다.
- `StripeConnectRestClientTest` 12건, `PayoutOnboardingAccessTest` 21건, `UserServiceApplicationTests` 1건 통과, 실패 0. 전체 스위트와 공유 Dev SQL은 실행하지 않았다. 이 브랜치에만 push한다.

## 2026-12-11

- 이슈 #41, PR #42, `feature/41-usShippingAddress`. 최신 head와 작업 트리가 같아 그 브랜치에서 이어서 고쳤다. 기존 stripe worktree는 사용하지 않았다.
- 팀 Sandbox의 같은 연결 계정에서 `UPDATE` 링크는 은행을 하나 더 남기지 않고 기존 은행을 바꿨다. 페이지 조회와 upsert는 그대로 두고, 추가 은행은 `POST /api/v1/users/{userId}/payout-accounts`의 `btok_`로 붙인다. 원본 계좌번호는 받지 않는다. `default_for_currency`는 보내지 않는다. Stripe가 `false`를 거절하기 때문이다.
- 수취 capability가 `active`이고 현재 제출분이 없으면 외부 계좌 status `new`, `verified`, `validated`를 `VERIFIED`로 둔다. `verification_failed`와 `errored`는 `FAILED`다. 그 외는 `PENDING`이다. `FAILED`와 `PENDING`은 기본이 될 수 없다.
- 자동 테스트: `StripeConnectRestClientTest` 14건, `PayoutOnboardingAccessTest` 24건, `UserServiceApplicationTests` 1건 통과. 그 뒤 폼에서 `default_for_currency`를 뺀 변경은 토큰 클라이언트 테스트와 OpenAPI 테스트를 다시 통과했다. 전체 스위트는 실행하지 않았다.
- 로컬 Sandbox: 같은 테스트 회원의 Stripe 은행이 2개로 남고, sync 뒤 회원 DB와 목록·단건 조회에 `VERIFIED` 2행이 있다. 다시 sync해도 같은 `accountId` 2개다. 공유 Dev·Prod DB, Gateway, 구매·정산은 바꾸지 않았다. 푸시, 머지, 배포는 하지 않았다.

## 2026-12-11

- 이슈 #41, PR #42, `feature/41-usShippingAddress`. Swagger 계좌 추가 본문 예시를 `{"bankAccountToken":"btok_..."}`로 맞추고, UPDATE 예시는 계좌 교체용으로 표시했다. 계좌 추가 로직이 이미 올라가 있던 로컬 회원 앱만 그 표시를 반영하려고 다시 띄웠다.
- 로컬 `127.0.0.1:13306`의 `member`만 읽었다. 계좌 행은 지우거나 심지 않았다. 계좌 추가 POST는 호출하지 않았다. 공유 Dev·Prod DB는 쓰지 않았다. `scripts/.local/stripe-bank-token`은 깃에 올리지 않는 로컬 토큰 화면이다. publishable key 변수는 비어 있다.
- OpenAPI 경로는 다시 확인한다. 단위 테스트는 다시 실행하지 않았다. 푸시, 머지, 배포는 하지 않았다.

## 2026-12-11

- 이슈 #41, PR #42, `feature/41-usShippingAddress`. 원격 HEAD `d8a4366`과 로컬 브랜치가 같았다. 작업 트리의 다계좌 `btok_` 추가를 유지했다.
- `dev` 복귀 기본값은 `https://dev-frontend-user-lemon.vercel.app/mypage/accounts`, `prod`는 `https://www.respark.shop/mypage/accounts`다. 갱신은 각 주소 뒤에 `?stripe=refresh`다. URL 환경변수가 있으면 덮어쓴다. `local` 프로필은 그대로다.
- `Deploy-Dev`와 `Deploy-Prod`는 저장소 Secret `STRIPE_SECRET_KEY`를 컨테이너 환경변수 `STRIPE_SECRET_KEY`로 넘긴다. Prod는 SSH `env`, `with.envs`, `docker run -e`까지 연결하고 `application-prod.yml`이 그 값을 읽는다. 별도 Prod 키 이름은 없다. URL Secret은 Prod 잡에 넣지 않는다.
- `./gradlew.bat test --offline` 25개 스위트, 180건 통과, 실패 0, 건너뜀 0. DB를 쓰지 않는다. `git diff --check`는 문제 없다. `localMysqlTest`, `stripeLocalTest`, 공유 Dev·Prod 실호출, SQL 실행, 배포, 머지는 하지 않았다. Gateway와 다른 레포는 바꾸지 않았다.
- Prod 잡의 메일 호스트·발신 주소, JWT 발급자·대상·유효 시간, Gateway 내부 토큰, Base64 길이 검사, Gateway terms 확인은 이번 변경에서 넣지 않았다. README에 현재 스크립트 기준으로 적었다.

## 2026-12-11

- 이슈 #41, PR #42. `member-init.sql` 주석을 프로시저 검사와 맞췄다. 베이스 테이블이 0개면 스키마 이름이 `user`여도 한 번 적용한다. 빈 Prod `user`가 이 경우다. 테이블이 있으면 멈추고, 이미 테이블이 있는 Dev `user`에는 `member-init.sql`과 `member-social-account.sql`을 다시 실행하지 않는다.
- 격리 MySQL 8.0 `127.0.0.1:33079`. develop 초기 SQL의 배송지 1행에 지역 컬럼이 없으면 `shipping-address-region.sql`은 `45000`으로 멈추고 행과 컬럼은 그대로다. 행이 0이면 `city`, `admin_area`, `country`가 생기고 `address_detail`은 NULL이다. 그 다음 `member-stripe-account.sql`을 적용한 스키마와, 빈 `user`에 `member-init.sql`을 적용한 스키마는 둘 다 `local` 프로필 `ddl-auto: validate`로 기동했다. `user`는 베이스 테이블 10개, 약관 4건, 프로시저 없음이다.
- `./gradlew.bat cleanTest test --offline` 25개 스위트, 180건 통과, 실패 0, 건너뜀 0. DB를 쓰지 않는다. `git diff --check`는 통과했다. 이번 턴의 Sandbox 호출은 없다. 같은 판매자 은행 두 개가 남은 기록은 이전 Sandbox 기록이다. 구매배송 계좌 선택과 실제 지급은 확인하지 않았다. 공유 Dev·Prod SQL, Secret, 머지, 배포는 하지 않았다.

## 2026-12-11

- 이슈 #37, PR #38, `feature/37-publicProfile`. `origin/develop` `6f00d76`을 일반 merge했다. Google 소셜 로그인, 기존 회원 인증, Dev 배포의 `GATEWAY_INTERNAL_TOKEN_SECRET_DEV` 전달을 남겼다.
- `GET /api/v1/users/{userId}/public-profile`은 토큰과 본문 없이 ACTIVE 회원의 `userId`, `nickname`, `profileImageKey`만 반환한다. 로그인 이메일과 회원 상태는 넣지 않는다. DB 변경은 없다.
- `./gradlew.bat test --offline` 23개 스위트, 142건 통과, 실패 0, 건너뜀 0. DB를 쓰지 않는다. `git diff --check`는 통과했다.
- Gateway PR #13은 `main`에 머지되어 `GET /api/v1/users/{uuid}/public-profile`만 공개다. 로컬 Gateway 경유 200과 401 비교는 하지 않았다. 공유 DB, Secret, 배포, 이 PR 머지는 하지 않았다.

## 2026-12-11

- 이슈 #41, PR #42, `feature/41-usShippingAddress`. `origin/develop` `0fa9952`(PR #38 공개 프로필)를 일반 merge했다. 공개 프로필과 배송지·Stripe를 같이 남겼다. `LoginSecurityConfig`의 payout 보호 매처도 남겼다.
- 충돌 파일은 `README.md`, `docs/ai-log.md`다. `ErrorCode`, Swagger, `docs/api-specification-fixed.csv`는 자동 병합 뒤 두 계약이 있는지 확인했다.
- `./gradlew.bat cleanTest test --offline` 25개 스위트, 183건 통과, 실패 0, 건너뜀 0. DB를 쓰지 않는다. 공개 프로필 무토큰 200, 본인 조회와 계좌 조회 무토큰 401, 다른 회원 계좌 조회 403이 그 테스트에 있다. `git diff --check`는 통과했다.
- 이번 턴은 Sandbox를 호출하지 않았다. 같은 판매자 은행 두 개가 남은 기록은 이전 Sandbox 기록이다. 공유 Dev·Prod SQL, 머지, 배포는 하지 않았다.

## 2026-12-12

- 이슈 #43, `feature/43-prodDeploySettings`. 기준 `origin/develop` `92f85e5`. `Deploy-Prod`가 `JWT_ISSUER_PROD`, `JWT_AUDIENCE_PROD`, `JWT_ACCESS_TOKEN_TTL_PROD`, 조직 `GATEWAY_INTERNAL_TOKEN_SECRET_PROD`, `MAIL_FROM_PROD`를 컨테이너 환경변수로 넘긴다. 연결은 job 환경변수, SSH `envs`, 비어 있음 검사, `docker run -e`다. `DB_URL_PROD`, `GOOGLE_CLIENT_ID`, `STRIPE_SECRET_KEY` 매핑은 그대로다.
- `application-prod.yml` SMTP는 Dev와 같은 Gmail `smtp.gmail.com`, `587`, STARTTLS `true`다. 계정·발신 주소·앱 비밀번호는 Secret이다. `DB_URL_PROD` 실제 대상은 확인하지 않았다. Secret 등록, 푸시, 배포, DB 변경은 하지 않았다.
- `./gradlew.bat test --offline --tests com.spark.user.email.EmailSenderConfigTest` 7건 통과, 실패 0, 건너뜀 0. DB를 쓰지 않는다. `git diff --check`는 통과했다.

## 2026-12-14

- 이슈 #49, `feature/49-refreshSessionLogout`. 기준 `origin/develop` `df1ed9a`. 이메일·Google 로그인이 같은 경로로 액세스 JWT와 리프레시 토큰을 발급한다. 응답 본문은 기존 프로필이고, 리프레시 토큰은 `X-Refresh-Token` 헤더다. 로그인·소셜 로그인·갱신 응답은 `Cache-Control: no-store`다.
- 세션은 로그인마다 하나다. 절대 만료 기본값은 `user.login-session.absolute-ttl` `P14D`이고 갱신해도 늘지 않는다. `JWT_ACCESS_TOKEN_TTL`과 Dev의 `PT1H` 설정, GitHub Secrets는 바꾸지 않았다. MySQL에는 SHA-256 hex만 저장한다.
- `POST /api/v1/auth/refresh`는 만료된 액세스 JWT로도 호출한다. 성공하면 토큰을 회전한다. 소진된 토큰을 다시 쓰면 그 세션을 폐기하고 `401`/`4105`이며, 그 폐기는 롤백되지 않는다. `POST /api/v1/auth/logout`은 현재 세션만 폐기하고 반복해도 `204`다. 비밀번호 변경·재설정·탈퇴 성공은 그 회원 세션을 같은 트랜잭션에서 모두 폐기한다.
- 신규 테이블 SQL은 `docs/sql/member-login-session.sql`이다. 빈 스키마용 `docs/sql/member-init.sql`에도 같은 테이블을 넣었다. `ddl-auto`는 `validate`이고 워크플로는 SQL을 실행하지 않는다.
- `./gradlew.bat test --offline` 26개 스위트, 187건 통과, 실패 0, 건너뜀 0. DB를 쓰지 않는다. `loginSessionMysqlTest` 10건은 `127.0.0.1:13306`의 새 스키마 `member_refresh_it`에서 통과했다. `member` 스키마에는 세션 테이블을 만들지 않았다. Google은 검증기를 모킹했고 실제 OAuth는 호출하지 않았다. Gateway, 공유 Dev·Prod DB, 머지, 배포는 하지 않았다.

## 2026-12-14

- PR #50 리뷰. 이메일 로그인은 BCrypt 뒤에 자격증명 행을 잠그고, 대조에 쓴 해시와 같으면 그 잠금을 유지한 채 세션을 연다. 해시가 다르면 `401`/`4100`이고 세션을 만들지 않는다. 비밀번호 변경·재설정은 같은 행을 잠근 뒤 해시를 바꾸고 세션을 폐기한다.
- 갱신 성공은 액세스 JWT 발급과 리프레시 토큰 회전을 한 트랜잭션에서 커밋한다. 발급이 실패하면 이전 토큰 소진이 롤백된다. 소진된 토큰 재사용 폐기는 그 트랜잭션이 커밋된 뒤 `401`/`4105`다.
- `./gradlew.bat test --offline` 26개 스위트, 187건 통과, 실패 0, 건너뜀 0. DB를 쓰지 않는다. `loginSessionMysqlTest` 13건은 `member_refresh_it`에서 통과했다. 동시 갱신, 갱신과 로그아웃 경합, 재사용 폐기 커밋을 다시 실행했다. 기존 `member` 스키마와 공유 Dev·Prod DB는 바꾸지 않았다.
