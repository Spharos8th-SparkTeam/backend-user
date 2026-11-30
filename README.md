# user-service

ReSpark 회원 서비스다. 회원, 이메일 인증, 약관, 배송지, 정산 계좌, 프로필 카드, 신고, 월간 멤버십, 관리자 계정을 다룬다.

로컬에서 가입을 확인하려면 Git Bash에서 Docker Desktop을 켠 뒤 `bash scripts/run-signup-local.sh`를 실행한다. 준비물, 출력 주소, 종료와 재실행은 아래 실행 방법에 있다.

`GET /api/v1/terms`는 시행 중인 약관 기준정보와 HTML 주소(`contentUrl`)를 조회한다. 약관 HTML 게시는 후속이다. `POST /api/v1/auth/signup`은 확인 200의 일회용 증표가 있는 요청만 회원, 비밀번호 해시, 약관 동의를 한 트랜잭션으로 저장한다. 발송 201에는 증표가 없다. 닉네임은 서버가 만들어 응답에 넣는다. 요청·응답 예시는 `docs/email-signup-api-examples.md`에 있다. 로그인, 소셜 가입, JWT는 아직 저장하지 않는다. 가입 후 자동 로그인과 메인(`/`) 이동은 이슈 #6의 인증 발급을 연결하는 후속 작업이다. `MAIL_HOST`가 있으면 SMTP로 인증번호를 보내고, 없으면 발송은 실패하고 챌린지는 롤백된다. Dev SMTP 값과 Config Client는 아직 없다. 회원 원장 엔티티는 `member` 테이블에 매핑한다.

SIGNUP 이메일 인증만 아래 제한을 적용한다. 수는 팀 합의 전 로컬 검증용 임시값이다.

- 같은 이메일 재발송 간격: 60초
- 같은 이메일 시간당 발송: 5회
- 잘못된 인증번호: 5회 실패 후 15분 잠금. 재발송만으로는 실패 횟수가 초기화되지 않는다.
- 인증번호 유효 시간: 10분. 명세에 없어 임시값이다. 15분 잠금이 끝나는 시점에는 그 전에 받은 번호가 만료되므로, 잠금 해제 후 새 번호를 받아 확인한 `verificationToken`으로 가입한다.
- 공개 이메일 인증은 `SIGNUP`만 처리한다. `PASSWORD_RESET`, `PASSWORD_CHANGE`, `WITHDRAW`는 `400`/`4012`로 거절하고 메일을 보내지 않는다.
- 신규 이메일 가입 비밀번호는 10~20자이며 숫자, 영문 대문자, 영문 소문자, 특수문자(`! ~ - * ^`) 중 3종류 이상이어야 한다. 규칙에 맞지 않으면 해시하기 전에 `400`/`4013`로 거절한다. UTF-8 기준 72바이트를 넘으면 해시하기 전에 `400`/`4011`로 거절한다. 로그인, 비밀번호 변경, 재설정에는 이 규칙을 적용하지 않는다.

제한에 걸리면 `429`이고 내부 코드는 `9000`(재발송 간격), `9001`(시간당 발송), `9002`(인증 시도)이다. 중복 이메일 `409`/`4009`는 409 코드 대역 합의 전 임시 번호다. 이메일 가입의 닉네임 충돌은 새 후보로 다시 저장한다. 한도 테이블은 `docs/ReSpark.sql`에 없다. 로컬 DB 적용 순서는 아래 실행 방법을 따른다. 공유 Dev·Prod DB에는 실행하지 않는다.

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

Windows Git Bash에서 실행한다. ZIP으로 받아 풀었다면 `.git`이 없어도 된다. 폴더 경로에 공백이 있어도 된다.

### 한 줄로 로컬 가입 테스트

Git Bash에서 Docker Desktop을 켠 뒤 저장소 루트에서 한 줄만 실행한다.

```bash
bash scripts/run-signup-local.sh
```

준비되면 스크립트가 다음 주소를 출력한다.

- Swagger URL: `http://127.0.0.1:18080/swagger-ui.html`
- Mailpit 수신함 URL: `http://127.0.0.1:18025`

Swagger에서 `GET /api/v1/terms`를 Execute 한다. Server response가 `200`이고 약관이 4건이면 앱과 테스트 DB가 준비된 것이다. 화면의 Example Value는 이번 호출 결과가 아니다. 필수 약관 ID를 고른 뒤의 발송, 메일 수신, 확인, 가입 순서는 [docs/email-signup-api-examples.md](docs/email-signup-api-examples.md)를 따른다.

준비물:

- Git Bash
- 켜져 있는 Docker Desktop
- Java 17 이상
- 이 폴더의 Gradle Wrapper(`gradlew`, `gradle/wrapper/gradle-wrapper.jar`, `gradle/wrapper/gradle-wrapper.properties`)
- `docs/sql/member-schema.sql`, `docs/sql/email-verification-limit.sql`

이 명령만 로컬 테스트용 MySQL과 Mailpit을 띄우고, 빈 테스트 DB에 SQL을 적용한 뒤 `local` 프로필로 회원 앱을 실행한다. 접속값은 이 스크립트가 만든 로컬 테스트 전용이다. Dev·Prod Secret은 읽지 않는다. 비밀번호는 출력하지 않고 `scripts/.local/`에만 둔다. 이 폴더는 커밋하지 않는다.

스크립트가 쓰는 주소는 기존 `member-mysql`, Mailpit와 겹치지 않게 잡았다. 이미 그 포트를 쓰는 프로그램이 있으면 그 대상을 끄거나 지우지 않고 스크립트가 끝난다.

- MySQL `127.0.0.1:13306`
- SMTP `127.0.0.1:11025`
- Mailpit 수신함 화면 `127.0.0.1:18025`
- 회원 앱 `127.0.0.1:18080`

백엔드 기본 URL은 `http://127.0.0.1:18080`이다. SMTP 포트 `11025`는 앱이 인증번호를 보내는 포트다. 수신함 화면 포트 `18025`는 브라우저로 메일을 보는 포트다. 둘은 다르다.

종료는 그 터미널에서 Ctrl+C다. 앱만 멈추고, 스크립트가 만든 MySQL·Mailpit와 회원 데이터는 남는다. 컨테이너까지 멈추고 데이터는 남기려면 `docker stop user-signup-mysql user-signup-mailpit`를 실행한다. 스크립트는 볼륨을 지우지 않는다.

재실행은 같은 명령이다. 테이블과 약관 시드 4건이 정상이면 SQL을 다시 넣지 않고, 이미 만든 회원은 유지된다. 약관 시드는 중복으로 쌓이지 않는다. 테이블이나 시드가 일부만 있으면 빠진 항목을 알리고, 데이터를 지우지 않은 채 종료한다.

프론트도 ZIP으로 받아 함께 보려면 프론트는 별도 터미널에서 실행하고, API 기본 주소 또는 개발 프록시를 위에서 출력한 백엔드 기본 URL에 맞춘다. 프론트 저장소는 수정하지 않는다.

### 수동 실행 (참고)

아래는 스크립트 없이 직접 띄울 때의 참고다. 위 한 줄 명령과 컨테이너, 포트가 다르다. `.git`이 있는 저장소에서 수동 실행할 때 브랜치를 확인한다.

Windows Git Bash 기준이다. 저장소 루트에서 가입 브랜치인지 먼저 확인한다.

```bash
git branch --show-current
git status -sb
```

출력의 브랜치는 `feature/4-emailSignUp`이어야 한다. 다른 작업 트리의 변경은 이 절차에 넣지 않는다.

기본 기동은 `standalone` 프로필이다. 아래만 실행하면 Swagger 화면은 열린다. `application-standalone.yml`이 데이터소스 자동 설정을 끄므로, 실제 가입에 필요한 DB 연결은 없다.

```bash
./gradlew bootRun
```

- Swagger UI: `http://127.0.0.1:8080/swagger-ui.html`
- OpenAPI: `http://127.0.0.1:8080/v3/api-docs`

실제 가입은 로컬 MySQL과 Mailpit를 쓴 뒤 `local` 프로필로 실행한다. `local`은 `dev`와 같다. 공유 Dev·Prod DB와 저장소 Secret은 쓰지 않는다. 비밀번호는 셸 변수로만 두고, 명령과 이 문서에 실제 값을 넣지 않는다.

```bash
export DB_URL='jdbc:mysql://127.0.0.1:3306/member'
export DB_USERNAME='root'
export DB_PASSWORD='로컬_비밀번호'
```

`로컬_비밀번호`는 로컬 `member-mysql`의 root 비밀번호로 바꾼다. 파일로 커밋하지 않는다.

### 로컬 MySQL

컨테이너 이름은 `member-mysql`이고 호스트 포트는 3306이다. 먼저 현재 상태를 본다.

```bash
docker ps -a --filter name=member-mysql
```

목록에 있고 멈춰 있으면 `docker start member-mysql`로 켠다. 컨테이너가 없을 때만 로컬 전용으로 만든다.

```bash
docker run -d --name member-mysql -p 127.0.0.1:3306:3306 \
  -e MYSQL_ROOT_PASSWORD="$DB_PASSWORD" \
  -e MYSQL_DATABASE=member \
  mysql:8.0
```

이미 DB가 있으면 SQL을 다시 넣기 전에 적용 상태를 확인한다.

```bash
docker exec -i member-mysql mysql -uroot -p"$DB_PASSWORD" member -e \
  "SHOW TABLES LIKE 'member'; SHOW TABLES LIKE 'email_challenge'; SHOW TABLES LIKE 'email_verification_limit'; SHOW TABLES LIKE 'terms_document'; SELECT terms_code, required_flag FROM terms_document ORDER BY terms_code;"
```

처음 한 번은 아래 순서다. `member` 테이블이 없을 때만 스키마를 적용한다. 테이블이 있는데 `member-schema.sql`을 다시 실행하면 `CREATE TABLE`에서 실패한다.

```bash
docker exec -i member-mysql mysql -uroot -p"$DB_PASSWORD" < docs/sql/member-schema.sql
```

`email_verification_limit` 테이블이 없을 때 한도 SQL을 적용한다. 이 파일은 `CREATE TABLE IF NOT EXISTS`라 로컬에서 다시 실행해도 기존 횟수를 지우지 않는다.

```bash
docker exec -i member-mysql mysql -uroot -p"$DB_PASSWORD" member < docs/sql/email-verification-limit.sql
```

약관 시드를 확인한다. `terms_document`는 4건이고, `SERVICE`, `PRIVACY`, `PAYMENT`의 `required_flag`는 1, `MARKETING`은 0이다. 행이 없으면 `member-schema.sql`의 시드가 적용되지 않은 것이다. 공유 Dev·Prod에는 이 SQL을 실행하지 않는다.

### Mailpit

계정 없는 로컬 수신함이다. SMTP 포트는 1025, 수신함은 `http://127.0.0.1:8025`다.

```bash
docker ps -a --filter name=mailpit
```

목록에 있고 멈춰 있으면 그 이름으로 `docker start` 한다. `MAIL_PORT`는 컨테이너 1025에 연결된 호스트 포트다. 아래 예시는 호스트도 1025다. 없을 때만 만든다.

```bash
docker run -d --name mailpit -p 127.0.0.1:1025:1025 -p 127.0.0.1:8025:8025 axllent/mailpit
```

### local 프로필

`DB_PASSWORD`가 없으면 기동하지 않는다. `MAIL_USERNAME`을 비우면 인증 없는 Mailpit로 보낼 수 있고, 이때 `MAIL_SMTP_STARTTLS`는 `false`다. 계정을 쓰는 Dev SMTP는 `MAIL_SMTP_STARTTLS=true`가 필수이며, 그 값과 Config Client는 아직 없다.

```bash
export DB_URL='jdbc:mysql://127.0.0.1:3306/member'
export DB_USERNAME='root'
export DB_PASSWORD='로컬_비밀번호'
export MAIL_HOST='127.0.0.1'
export MAIL_PORT='1025'
export MAIL_USERNAME=''
export MAIL_FROM='noreply@example.com'
export MAIL_SMTP_STARTTLS='false'
export SERVER_PORT='8080'
./gradlew bootRun --args='--spring.profiles.active=local'
```

Swagger에서 약관 조회, 발송, 확인, 가입 순서는 `docs/email-signup-api-examples.md`를 따른다. 포트를 바꾸려면 `SERVER_PORT`를 지정한다.

## 환경변수

로컬 DB 프로필은 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`를 읽는다. URL 기본값은 `jdbc:mysql://localhost:3306/member`이고, 사용자 기본값은 `root`다. 비밀번호 기본값은 없다. SMTP는 `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`, `MAIL_SMTP_STARTTLS`를 읽는다. 호스트가 없으면 메일을 보내지 않는다. 계정을 사용하는 Dev SMTP는 `MAIL_SMTP_STARTTLS=true`가 필수다. 값이 없거나 `true`가 아니면 애플리케이션이 기동하지 않는다. 계정이 없는 로컬 Mailpit는 `MAIL_HOST=127.0.0.1`, `MAIL_PORT=1025`, `MAIL_SMTP_STARTTLS=false`로 보낸다. 수신함은 `http://127.0.0.1:8025`다. 예시는 `.env.example`에 있다. Dev 환경의 실제 SMTP 값과 Config Client 연결은 아직 없다.

배포 워크플로는 Dev DB Secret `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`와 Prod DB Secret `DB_URL_PROD`, `DB_USERNAME_PROD`, `DB_PASSWORD_PROD`를 컨테이너에 넘긴다. Docker Hub와 Prod SSH는 Organization Secret `DOCKER_USERNAME`, `DOCKER_PASSWORD`, `HOST_EC2`, `EC2_KEY`를 사용한다.

Secret 값은 이 문서와 소스에 적지 않는다. `prod` 프로필은 아직 데이터소스를 켜지 않는다.

## 배포

`Deploy-Dev` job은 워크플로에서 주석 처리되어 있다. `develop` 머지만으로 Dev 자동 배포를 기대할 수 없다. `main` 머지 시 `Deploy-Prod`는 활성이다. `prod` 프로필은 데이터소스를 켜지 않으므로 Prod DB 연결은 별도 배포 작업이다. 이미지는 `user-service`다. 절차 문서는 `docs/cicd-log-guide.md`다. 가이드의 Dev 배포 설명은 주석 처리된 job과 다르다.
