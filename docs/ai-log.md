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
