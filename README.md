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

가입 PR의 최신 브랜치 ZIP을 풀고 Docker Desktop을 켠다. Git Bash에서 저장소 루트를 열어 아래 명령을 실행한다.

실행 전에 팀에서 안내받은 시연용 Gmail 발신 주소와 **해당 계정의 Google 앱 비밀번호**를 준비한다. 직접 발급하는 경우 [Google 계정에서 2단계 인증을 켠 뒤 앱 비밀번호를 생성한다](https://support.google.com/accounts/answer/185833?hl=ko). 터미널의 `발신 Gmail 주소`와 `Gmail 앱 비밀번호`에 각각 입력한다. 앱 비밀번호 입력은 화면에 표시되지 않는다.

```bash
bash scripts/run-signup-local.sh
```

준비되면 스크립트가 다음 주소를 출력한다.

- 백엔드 기본 URL: `http://127.0.0.1:18080`
- Swagger URL: `http://127.0.0.1:18080/swagger-ui.html`

`GET /api/v1/terms`의 실제 응답이 `200`이고 약관이 4건이면 로컬 DB 연결을 확인한 것이다. 이어서 [Swagger 가입 가이드](docs/email-signup-api-examples.md)의 발송 → 확인 → 최종 가입 순서로 진행한다. **세 요청의 `email`을 모두 같은 실제 수신 주소로 바꾼다.** 확인에는 받은 6자리 번호를, 최종 가입에는 확인 `200`의 `verificationToken`을 넣는다. 기본 시드의 필수 약관 ID 3개는 가입 예시에 들어 있다. 다른 약관 데이터가 적용된 환경에서는 약관 조회 응답의 필수 ID를 사용한다.

준비물:

- Git Bash
- 켜져 있는 Docker Desktop
- Java 17 이상
- 시연용 Gmail 발신 주소와 Google 앱 비밀번호
- 이 폴더의 Gradle Wrapper(`gradlew`, `gradle/wrapper/gradle-wrapper.jar`, `gradle/wrapper/gradle-wrapper.properties`)
- `docs/sql/member-schema.sql`, `docs/sql/email-verification-limit.sql`

이 명령은 로컬 테스트용 MySQL만 띄운다. Mailpit은 실행하지 않는다. 빈 테스트 DB에만 `docs/sql/member-schema.sql`과 `docs/sql/email-verification-limit.sql`을 적용하고, 테이블과 약관 시드가 정상이면 SQL을 다시 넣지 않는다. 그 다음 `local` 프로필로 회원 앱을 실행한다. 메일은 Gmail SMTP `smtp.gmail.com:587`과 `MAIL_SMTP_STARTTLS=true`로 보낸다. 발신 Gmail 주소와 앱 비밀번호는 `MAIL_USERNAME`, `MAIL_PASSWORD`가 있으면 그 값을 쓰고, 없으면 터미널에서 받는다. 앱 비밀번호 입력은 화면에 보이지 않는다. `MAIL_FROM`은 그 발신 주소다. 앱 비밀번호는 스크립트, Git, ZIP, 로그에 남기지 않는다. DB 접속값은 이 스크립트가 만든 로컬 테스트 전용이다. Dev·Prod Secret은 읽지 않는다. MySQL 비밀번호는 출력하지 않고 `scripts/.local/`에만 둔다. 이 폴더는 커밋하지 않는다.

스크립트가 쓰는 주소는 기존 `member-mysql`과 겹치지 않게 잡았다. 이미 그 포트를 쓰는 프로그램이 있으면 그 대상을 끄거나 지우지 않고 스크립트가 끝난다.

- MySQL `127.0.0.1:13306`
- 회원 앱 `127.0.0.1:18080`

백엔드 기본 URL은 `http://127.0.0.1:18080`이다. 인증번호는 이 주소의 수신함 화면이 아니라, 발송 요청에 입력한 주소의 실제 이메일함에서 본다.

종료는 그 터미널에서 Ctrl+C다. 앱만 멈추고, 스크립트가 만든 MySQL과 회원 데이터는 남는다. 컨테이너까지 멈추고 데이터는 남기려면 `docker stop user-signup-mysql`를 실행한다. 스크립트는 볼륨을 지우지 않는다.

재실행은 같은 명령이다. 테이블과 약관 시드 4건이 정상이면 SQL을 다시 넣지 않고, 이미 만든 회원은 유지된다. 약관 시드는 중복으로 쌓이지 않는다. 테이블이나 시드가 일부만 있으면 빠진 항목을 알리고, 데이터를 지우지 않은 채 종료한다.

프론트도 ZIP으로 받아 함께 보려면 프론트는 별도 터미널에서 실행한다. 프론트 저장소는 수정하지 않고, 그 프론트가 호출하는 API 주소만 스크립트가 출력한 백엔드 기본 URL에 맞춘다.

- API 주소를 환경변수로 받는 프론트는 그 값을 출력된 백엔드 기본 URL로 둔다. Next.js에서 브라우저에 노출하는 값은 `NEXT_PUBLIC_`으로 시작한다. 예: `NEXT_PUBLIC_API_URL=http://127.0.0.1:18080`. 이 값은 개발 서버를 다시 실행해야 반영된다.
- 개발 서버 프록시를 쓰는 프론트는 프록시 대상을 같은 URL로 둔다. Next.js rewrite의 destination, Vite `server.proxy`의 target이 `http://127.0.0.1:18080`이어야 한다. 주소를 바꾼 뒤 프론트 개발 서버를 다시 실행한다.

### 팀원 수동 테스트 (PR #10 프로필 수정)

이 절은 `feature/8-profileUpdate`(PR #10) HEAD만으로 따라 하는 절차다. 현재 PR에는 JWT 본인 확인(`CurrentMember.requireOwnUser`)이 **없다**. 저장·조회만 확인한다. 미인증 `401`·타인 `403`은 아래 **#7 반영 뒤** 절에서만 실행한다.

#### 공통 준비

| 항목 | 값 |
|---|---|
| 브랜치 | `feature/8-profileUpdate` |
| 시작 명령 | `bash scripts/run-signup-local.sh` |
| Docker | Desktop 켠 뒤 스크립트가 `user-signup-mysql` 준비 |
| 앱 | `http://127.0.0.1:18080` |
| Swagger | `http://127.0.0.1:18080/swagger-ui.html` |
| Workbench 호스트·포트·스키마 | `127.0.0.1` / `13306` / `member` |

팀 수동 기동의 `member-mysql`(`3306`)과 구분해 `13306`을 쓴다. 이 브랜치에는 `run-login-local.sh`가 없다.

#### 현재 PR에서 실행 가능 (저장·조회)

기존 테스트 회원이 있으면 그 `member_uuid`를 `userId`로 쓴다. 없으면 먼저 [Swagger 가입 가이드](docs/email-signup-api-examples.md)로 가입 `201`을 만들고 응답의 `userId`를 쓴다.

경로:

- `PATCH /api/v1/users/{userId}`
- `GET /api/v1/users/{userId}`

복붙용 JSON (가짜 값):

```json
{
  "nickname": "manualNick01",
  "profileImageKey": "profiles/example-key.png",
  "preferredLanguage": "en"
}
```

클릭 순서:

1. Git Bash에서 `bash scripts/run-signup-local.sh`를 실행한다. 신규 가입이 필요하면 터미널에 발신 Gmail·앱 비밀번호를 직접 입력한다.
2. Swagger → 태그 **회원** → `PATCH /api/v1/users/{userId}` → **Try it out**.
3. Path `userId`에 회원 UUID를 넣고, Request body에 위 JSON을 붙인다. 일부만 바꾸려면 다른 필드를 빼도 된다(요청에 없는 필드는 유지).
4. **Execute**. 기대: HTTP `200`. 응답의 `nickname`·`profileImageKey`·`preferredLanguage`가 요청과 같다.
5. 같은 태그에서 `GET /api/v1/users/{userId}` → **Try it out** → 같은 `userId` → **Execute**. 기대: `200`, PATCH에서 바꾼 값이 그대로다.
6. MySQL Workbench에서 연결: Host `127.0.0.1`, Port `13306`, Default Schema `member`.
7. 테이블 `member`에서 `member_uuid`가 그 UUID인 행을 연다. `nickname`, `profile_image_key`, `preferred_language`가 GET 응답과 같은지 확인한다.

#### #7 머지·동기화 뒤에 실행 (JWT 본인 확인)

현재 PR HEAD의 `UserService.getUser` / `updateUser`에는 `requireOwnUser`가 없다. 로컬 통합본(`user-repo-wt-cross-verify`)에만 `#7`의 `CurrentMember.requireOwnUser`와 프로필 저장이 함께 있다. **이 PR로 인가 코드를 옮기지 않는다.**

`#7`이 반영된 뒤(또는 로그인 브랜치를 합친 뒤)에만 아래를 한다.

1. 로그인 스크립트가 있는 트리에서 `bash scripts/run-login-local.sh --login-only`로 띄운다.
2. `POST /api/v1/auth/login` `200` → Response headers의 Bearer에서 토큰 문자열만 복사 → Swagger **Authorize**(Bearer 없이) → Path `userId`는 로그인 본문 UUID.
3. 본인 `PATCH` `200` → 본인 `GET` `200` → Workbench `member.member`에서 같은 `member_uuid` 값 유지 확인.
4. Authorize 없이 `PATCH`/`GET`. 기대: `401`. DB 값은 바뀌지 않는다.
5. 다른 회원 UUID로 `PATCH`/`GET`. 기대: `403`. 대상 행의 닉네임·이미지키·언어는 그대로다.

#### 실제 통과 기록

| 구분 | 상태 |
|---|---|
| PR 단독 (`084a5ec`) | PATCH·GET·DB 일치는 단위·`localMysqlTest`로 확인. Swagger 수동은 팀원이 위 순서로 재현 |
| 로컬 통합본 | JWT 본인 PATCH/GET·401·403은 통합 worktree에서 확인. 현재 PR HEAD에는 인가 없음 |
| 아직 미검증 | 이 PR HEAD만으로의 미인증·타인 거절 |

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

실제 가입은 로컬 MySQL과 Gmail SMTP를 쓴 뒤 `local` 프로필로 실행한다. `local`은 `dev`와 같다. 공유 Dev·Prod DB와 저장소 Secret은 쓰지 않는다. 앱 비밀번호는 셸 변수로만 두고, 명령과 이 문서에 실제 값을 넣지 않는다.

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

### local 프로필

`DB_PASSWORD`가 없으면 기동하지 않는다. 수동 실행도 시작 명령과 같이 Gmail SMTP를 쓴다. `MAIL_USERNAME`은 발신 Gmail 주소, `MAIL_PASSWORD`는 그 계정의 앱 비밀번호, `MAIL_FROM`은 발신 주소와 같다. `MAIL_SMTP_STARTTLS=true`가 아니면 기동하지 않는다. 앱 비밀번호는 아래 명령의 숨김 입력창에 넣는다. Dev SMTP 값과 Config Client는 아직 없다.

```bash
export DB_URL='jdbc:mysql://127.0.0.1:3306/member'
export DB_USERNAME='root'
export DB_PASSWORD='로컬_비밀번호'
export MAIL_HOST='smtp.gmail.com'
export MAIL_PORT='587'
export MAIL_USERNAME='발신_Gmail_주소'
read -r -s -p 'Gmail 앱 비밀번호: ' MAIL_PASSWORD
printf '\n'
export MAIL_PASSWORD="${MAIL_PASSWORD//[[:space:]]/}"
export MAIL_FROM="$MAIL_USERNAME"
export MAIL_SMTP_STARTTLS='true'
export SERVER_PORT='8080'
./gradlew bootRun --args='--spring.profiles.active=local'
```

Swagger에서 약관 조회, 발송, 확인, 가입 순서는 `docs/email-signup-api-examples.md`를 따른다. 인증번호는 발송 요청에 입력한 주소의 실제 이메일함에서 확인한다. 포트를 바꾸려면 `SERVER_PORT`를 지정한다.

## 환경변수

로컬 DB 프로필은 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`를 읽는다. URL 기본값은 `jdbc:mysql://localhost:3306/member`이고, 사용자 기본값은 `root`다. 비밀번호 기본값은 없다. SMTP는 `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`, `MAIL_SMTP_STARTTLS`를 읽는다. 호스트가 없으면 메일을 보내지 않는다. 계정을 사용하는 SMTP는 `MAIL_SMTP_STARTTLS=true`가 필수다. 값이 없거나 `true`가 아니면 애플리케이션이 기동하지 않는다. 시작 명령은 `MAIL_HOST=smtp.gmail.com`, `MAIL_PORT=587`, `MAIL_SMTP_STARTTLS=true`를 쓰고, `MAIL_FROM`은 `MAIL_USERNAME`과 같은 발신 주소다. 인증번호는 발송 요청에 입력한 주소의 실제 이메일함에서 확인한다. 예시는 `.env.example`에 있다. Dev 환경의 실제 SMTP 값과 Config Client 연결은 아직 없다.

배포 워크플로는 Dev DB Secret `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`와 Prod DB Secret `DB_URL_PROD`, `DB_USERNAME_PROD`, `DB_PASSWORD_PROD`를 컨테이너에 넘긴다. Docker Hub와 Prod SSH는 Organization Secret `DOCKER_USERNAME`, `DOCKER_PASSWORD`, `HOST_EC2`, `EC2_KEY`를 사용한다.

Secret 값은 이 문서와 소스에 적지 않는다. `prod` 프로필은 아직 데이터소스를 켜지 않는다.

## 배포

`Deploy-Dev` job은 워크플로에서 주석 처리되어 있다. `develop` 머지만으로 Dev 자동 배포를 기대할 수 없다. `main` 머지 시 `Deploy-Prod`는 활성이다. `prod` 프로필은 데이터소스를 켜지 않으므로 Prod DB 연결은 별도 배포 작업이다. 이미지는 `user-service`다. 절차 문서는 `docs/cicd-log-guide.md`다. 가이드의 Dev 배포 설명은 주석 처리된 job과 다르다.
