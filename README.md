# user-service

ReSpark 회원 서비스다. 회원, 이메일 인증, 약관, 배송지, 정산 계좌, 프로필 카드, 신고, 월간 멤버십, 관리자 계정을 다룬다.

로컬 가입은 기존 MySQL에 빈 회원 DB를 한 번 만든 뒤, IDE 또는 저장소 루트의 Gradle `bootRun`으로 `local` 프로필을 실행한다. 준비물, 입력 위치, Swagger와 Workbench 확인은 아래 실행 방법에 있다.

`GET /api/v1/terms`는 시행 중인 약관 기준정보와 HTML 주소(`contentUrl`)를 조회한다. 약관 HTML 게시는 후속이다. `POST /api/v1/auth/signup`은 확인 200의 일회용 증표가 있는 요청만 회원, 비밀번호 해시, 약관 동의를 한 트랜잭션으로 저장한다. 발송 201에는 증표가 없다. 닉네임은 서버가 만들어 응답에 넣는다. 요청·응답 예시는 `docs/email-signup-api-examples.md`에 있다. 로그인, 소셜 가입, JWT는 아직 저장하지 않는다. 가입 후 자동 로그인과 메인(`/`) 이동은 이슈 #6의 인증 발급을 연결하는 후속 작업이다. `MAIL_HOST`가 있으면 SMTP로 인증번호를 보내고, 없으면 발송은 실패하고 챌린지는 롤백된다. Gmail은 `smtp.gmail.com:587`과 STARTTLS를 쓰고, 발신 계정·발신 주소·앱 비밀번호는 환경마다 주입한다. 이 저장소에는 Config Server 클라이언트가 없다. 회원 원장 엔티티는 `member` 테이블에 매핑한다. 로그인 저장과 JWT 발급은 이슈 #6이며 이 브랜치에 포함하지 않는다.

SIGNUP 이메일 인증만 아래 제한을 적용한다. 수는 팀 합의 전 로컬 검증용 임시값이다.

- 같은 이메일 재발송 간격: 60초
- 같은 이메일 시간당 발송: 5회
- 잘못된 인증번호: 5회 실패 후 15분 잠금. 재발송만으로는 실패 횟수가 초기화되지 않는다.
- 인증번호 유효 시간: 10분. 명세에 없어 임시값이다. 15분 잠금이 끝나는 시점에는 그 전에 받은 번호가 만료되므로, 잠금 해제 후 새 번호를 받아 확인한 `verificationToken`으로 가입한다.
- 공개 이메일 인증은 `SIGNUP`만 처리한다. `PASSWORD_RESET`, `PASSWORD_CHANGE`, `WITHDRAW`는 `400`/`4012`로 거절하고 메일을 보내지 않는다.
- 신규 이메일 가입 비밀번호는 10~20자이며 숫자, 영문 대문자, 영문 소문자, 특수문자(`! ~ - * ^`) 중 3종류 이상이어야 한다. 규칙에 맞지 않으면 해시하기 전에 `400`/`4013`로 거절한다. UTF-8 기준 72바이트를 넘으면 해시하기 전에 `400`/`4011`로 거절한다. 로그인, 비밀번호 변경, 재설정에는 이 규칙을 적용하지 않는다.

제한에 걸리면 `429`이고 내부 코드는 `9000`(재발송 간격), `9001`(시간당 발송), `9002`(인증 시도)이다. 중복 이메일 `409`/`4009`는 409 코드 대역 합의 전 임시 번호다. 이메일 가입의 닉네임 충돌은 새 후보로 다시 저장한다. 한도 테이블은 `docs/ReSpark.sql`에 없다. 빈 회원 DB에는 Flyway `V3`가 만든다. 테이블이 이미 있는 DB와 공유 Dev·Prod에는 상태를 확인하기 전에 적용하지 않는다.

## 주요 기능

- `POST /api/v1/email/verifications`
- `POST /api/v1/auth/signup`, `/login`, `/social/signup`, `/social/login`, `/logout`, `/password/reset`, `PATCH /password`
- `GET`, `PATCH`, `DELETE /api/v1/users/{userId}`
- `POST`, `GET /api/v1/users/{userId}/address`, `/account`
- `GET /api/v1/terms`, `GET /api/v1/admin/{userId}`

## 기술 스택

- Java 17
- Spring Boot 4.0.10
- Flyway 11.14.1
- MySQL 8.0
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

스키마 변경 파일은 `src/main/resources/db/migration`에 둔다.

## 실행 방법

Mac은 터미널 또는 IntelliJ, Windows는 PowerShell 또는 IntelliJ에서 저장소 루트를 연다. JDK 17이 `java -version`에 보여야 한다. Gradle Wrapper(`gradlew`, `gradle/wrapper/gradle-wrapper.jar`, `gradle/wrapper/gradle-wrapper.properties`)가 있으면 별도 Gradle 설치는 필요 없다.

준비물:

| 항목 | 입력 위치 |
|---|---|
| 기존 MySQL 8.0과 Workbench 접속 | 평소 쓰는 호스트, 포트, 계정. 예시 호스트는 `localhost`, 포트는 `3306` |
| 빈 회원 DB | Workbench에서 한 번 생성. 로컬 예시 이름은 `member`. Dev·Prod 이름은 `user` |
| JDK 17 | IDE Project SDK, 또는 터미널 `java -version` |
| `local` 프로필 | IDE Active profiles. 기본값도 `local` |
| DB 접속 | `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` |
| Gmail SMTP | `MAIL_HOST=smtp.gmail.com`, `MAIL_PORT=587`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`, `MAIL_SMTP_STARTTLS=true` |
| JWT | `JWT_PRIVATE_KEY`, `JWT_PUBLIC_KEY`, `JWT_ISSUER`, `JWT_AUDIENCE`, `JWT_ACCESS_TOKEN_TTL`. 이 브랜치 로그인은 토큰을 발급하지 않는다. 배포 컨테이너에는 회원 서비스만 넣는다 |

앱 비밀번호는 [Google 계정에서 2단계 인증을 켠 뒤 앱 비밀번호를 생성한다](https://support.google.com/accounts/answer/185833?hl=ko). 실제 비밀번호, 앱 비밀번호, JWT는 저장소와 이 문서에 적지 않는다. 이름과 자리표시는 `.env.example`에 있다.

### 1. 빈 회원 DB

Workbench에서 평소 접속을 연다. 로컬에서 처음 한 번은 빈 데이터베이스만 만든다. 앱은 이 데이터베이스를 만들지 않는다.

```sql
CREATE DATABASE member
  DEFAULT CHARACTER SET utf8mb4
  DEFAULT COLLATE utf8mb4_0900_ai_ci;
```

접속에 이미 다른 이름을 쓰고 있으면 그 이름을 만들고, 아래 `DB_URL`의 데이터베이스 이름과 같게 한다. Dev·Prod 데이터베이스 이름은 `user`다. `USE member`, `CREATE DATABASE`, `member_query`가 들어 있는 `docs/sql/member-schema.sql`은 설계 추출본이라 실행하지 않는다.

`member_query.profile_card`는 현재 회원 앱이 읽지 않는다. Flyway는 만들지 않는다. 나중에 그 스키마가 필요하면 DBA가 `member_query`를 따로 만들고, 앱 DB 사용자에게 그 스키마 권한을 준다. 앱 사용자는 대상 스키마에 `SELECT`, `INSERT`, `UPDATE`, `DELETE`와 마이그레이션용 `CREATE`, `ALTER`, `INDEX`가 필요하다.

### 2. 이미 테이블이 있는 DB

빈 데이터베이스가 아니면 앱을 켜기 전에 Workbench에서 대상 스키마를 선택하고 아래를 실행한다.

```sql
SELECT TABLE_NAME
FROM information_schema.TABLES
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_TYPE = 'BASE TABLE'
ORDER BY TABLE_NAME;
```

`flyway_schema_history`가 없으면 다음 조회는 실패한다. 그 실패는 이력 테이블이 아직 없다는 뜻이다.

```sql
SELECT installed_rank, version, description, success
FROM flyway_schema_history
ORDER BY installed_rank;
```

이력이 없고 테이블이 있으면 앱은 기동을 멈춘다. `baseline-on-migrate`는 꺼져 있다. 기존 행을 지우거나 자동 baseline으로 건너뛰지 않는다. 컬럼이 `V1`~`V3`와 같은지 비교한 뒤에만, 그 스키마에 한해 baseline 버전을 사람이 정한다. 일부만 같으면 baseline으로 넘기지 않는다. 공유 Dev·Prod `user` 스키마는 상태를 보고 확인을 받은 뒤에만 이 절차를 진행한다.

### 3. IDE에서 한 번 설정

IntelliJ에서 `com.spark.user.UserServiceApplication` 실행 구성을 만든다.

- JDK: 17
- Active profiles: `local`
- Working directory: 저장소 루트
- Environment variables:

```text
DB_URL=jdbc:mysql://localhost:3306/member
DB_USERNAME=root
DB_PASSWORD=<로컬 DB 비밀번호>
MAIL_HOST=smtp.gmail.com
MAIL_PORT=587
MAIL_USERNAME=<발신 Gmail 주소>
MAIL_PASSWORD=<Gmail 앱 비밀번호>
MAIL_FROM=<발신 Gmail 주소>
MAIL_SMTP_STARTTLS=true
JWT_PRIVATE_KEY=
JWT_PUBLIC_KEY=
JWT_ISSUER=http://user-service.local
JWT_AUDIENCE=respark
JWT_ACCESS_TOKEN_TTL=PT30M
```

`DB_URL`의 호스트, 포트, 데이터베이스 이름은 Workbench 접속과 같다. 비밀번호 기본값은 없다. Run을 누른다. 같은 값은 다음 실행에 다시 묻지 않는다.

### 4. Gradle bootRun

저장소 루트에서 실행한다. IDE에 넣은 것과 같은 환경변수를 셸에 둔다.

macOS Terminal:

```bash
export DB_URL='jdbc:mysql://localhost:3306/member'
export DB_USERNAME='root'
export DB_PASSWORD='로컬_비밀번호'
export MAIL_HOST='smtp.gmail.com'
export MAIL_PORT='587'
export MAIL_USERNAME='발신_Gmail_주소'
export MAIL_PASSWORD='앱_비밀번호'
export MAIL_FROM="$MAIL_USERNAME"
export MAIL_SMTP_STARTTLS='true'
./gradlew bootRun
```

Windows PowerShell:

```powershell
$env:DB_URL = "jdbc:mysql://localhost:3306/member"
$env:DB_USERNAME = "root"
$env:DB_PASSWORD = "로컬_비밀번호"
$env:MAIL_HOST = "smtp.gmail.com"
$env:MAIL_PORT = "587"
$env:MAIL_USERNAME = "발신_Gmail_주소"
$env:MAIL_PASSWORD = "앱_비밀번호"
$env:MAIL_FROM = $env:MAIL_USERNAME
$env:MAIL_SMTP_STARTTLS = "true"
.\gradlew.bat bootRun
```

기본 프로필이 `local`이라 프로필 인자는 필요 없다. `local`은 `dev`를 포함한다. `DB_PASSWORD`가 없으면 기동하지 않는다.

### 5. Swagger와 Workbench

로그에서 `Tomcat started on port` 뒤의 포트를 본다. 기본값은 `8080`이다. 그 포트의 Swagger는 `http://127.0.0.1:<port>/swagger-ui.html` 이다.

`GET /api/v1/terms`가 `200`이고 약관 4건이면 Flyway와 DB 연결을 확인한 것이다. 이어서 [Swagger 가입 가이드](docs/email-signup-api-examples.md)의 발송, 확인, 최종 가입을 진행한다. 세 요청의 `email`은 메일을 받을 같은 주소다. 인증번호는 그 주소의 실제 이메일함에서 확인하고, 가입에는 확인 `200`의 `verificationToken`을 넣는다.

저장 결과는 새 접속을 만들지 않고, Workbench의 기존 접속에서 `DB_URL`의 스키마를 연다. `member` 테이블의 `member_uuid`를 본다. 비밀번호와 토큰 원문은 보지 않는다.

앱을 멈추면 프로세스는 종료되고 DB의 회원과 `flyway_schema_history`는 남는다. 다시 Run하면 적용된 버전은 다시 실행하지 않는다.

프론트가 API 주소를 환경변수로 받으면 그 값을 로그에 나온 백엔드 주소로 둔다. Next.js에서 브라우저에 노출하는 값은 `NEXT_PUBLIC_`으로 시작한다. 예: `NEXT_PUBLIC_API_URL=http://127.0.0.1:8080`. 주소를 바꾼 뒤 프론트 개발 서버를 다시 실행한다.

DB 없는 기존 테스트는 `standalone` 프로필로 유지한다. `./gradlew test`는 그 프로필의 테스트를 실행하고, 개발자가 지정한 회원 DB에는 연결하지 않는다.

## 환경변수

로컬 `local`/`dev`는 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`를 읽는다. 워크플로 환경변수 `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`가 있으면 그 값이 우선한다. URL 기본값은 `jdbc:mysql://localhost:3306/member`이고, 사용자 기본값은 `root`다. 비밀번호 기본값은 없다. `prod`는 URL 기본값이 없어서 비밀값이 없으면 기동하지 않는다.

SMTP는 `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`, `MAIL_SMTP_STARTTLS`를 읽는다. 호스트가 없으면 메일을 보내지 않는다. 계정이 있으면 `MAIL_SMTP_STARTTLS=true`가 아니면 기동하지 않는다. 배포는 `smtp.gmail.com`, `587`, `true`를 컨테이너에 넣고, 계정·발신 주소·앱 비밀번호만 Secret으로 둔다.

JWT 환경변수는 회원 서비스 컨테이너에만 전달한다. 이 브랜치에는 발급 코드가 없다. 개인키는 PKCS#8 PEM, 공개키는 X.509 PEM이다. 줄바꿈은 `\n`으로 한 줄에 넣어도 된다.

Secret 이름은 아래다. 값은 GitHub Actions에만 둔다.

| 용도 | Dev Secret | Prod Secret |
|---|---|---|
| DB URL | `SPRING_DATASOURCE_URL` | `DB_URL_PROD` |
| DB 사용자 | `SPRING_DATASOURCE_USERNAME` | `DB_USERNAME_PROD` |
| DB 비밀번호 | `SPRING_DATASOURCE_PASSWORD` | `DB_PASSWORD_PROD` |
| 발신 계정 | `MAIL_USERNAME` | `MAIL_USERNAME_PROD` |
| 앱 비밀번호 | `MAIL_PASSWORD` | `MAIL_PASSWORD_PROD` |
| 발신 주소 | `MAIL_FROM` | `MAIL_FROM_PROD` |
| JWT 개인키 | `JWT_PRIVATE_KEY` | `JWT_PRIVATE_KEY_PROD` |
| JWT 공개키 | `JWT_PUBLIC_KEY` | `JWT_PUBLIC_KEY_PROD` |
| 발급자 | `JWT_ISSUER` | `JWT_ISSUER_PROD` |
| 대상 | `JWT_AUDIENCE` | `JWT_AUDIENCE_PROD` |
| 유효 시간 | `JWT_ACCESS_TOKEN_TTL` | `JWT_ACCESS_TOKEN_TTL_PROD` |

DB URL은 컨테이너에서 열리는 주소이고 스키마는 `user`다. 예: `jdbc:mysql://<DB_HOST>:3306/user`. Docker Hub와 Prod SSH는 Organization Secret `DOCKER_USERNAME`, `DOCKER_PASSWORD`, `HOST_EC2`, `EC2_KEY`를 쓴다. Kafka Secret은 넣지 않는다. Prod Eureka 환경변수는 필요 여부가 확인되기 전에는 넣지 않는다.

## 배포

가이드 `docs/cicd-log-guide.md`는 `develop` 머지 때 Dev, `main` 머지 때 Prod다. 이 저장소의 `Deploy-Dev` job은 아직 주석이다. 공유 Dev의 `user` 스키마를 확인하기 전에는 켜지 않는다. 주석 안의 `docker run`은 `SPRING_PROFILES_ACTIVE=dev`, DB, Gmail SMTP, JWT를 `user-service` 컨테이너에 넣는다. Dev 러너는 `self-hosted`, `Windows`, `X64`이고 Docker 네트워크는 `spharos`다. 네트워크가 없으면 그 job이 만든다.

`Deploy-Prod`는 `main` 머지 때 활성이다. Ubuntu EC2에서 `spharos` 네트워크의 Docker로 `prod` 프로필을 실행한다. `prod`는 데이터소스, JPA `validate`, Flyway를 켠다. Swagger는 끈다. Prod Eureka 환경변수는 넣지 않는다.

Flyway는 배포 잡이 SQL을 따로 실행하는 위치가 아니라, 앱 컨테이너가 기동할 때 JDBC URL의 스키마에서 실행한다. `develop` 또는 `main`에 이 변경을 머지하면 해당 환경의 `user` 데이터베이스에 버전이 적용된다. 대상 스키마의 현재 테이블과 `flyway_schema_history`를 확인하기 전에는 머지하지 않는다.

이미지는 `user-service`다. 이 저장소에는 Config Server 클라이언트가 없고, 위 Secret을 `docker run -e`로 전달한다.
