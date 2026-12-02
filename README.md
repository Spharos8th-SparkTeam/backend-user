# user-service

ReSpark 회원 서비스다. 회원, 이메일 인증, 약관, 배송지, 정산 계좌, 프로필 카드, 신고, 월간 멤버십, 관리자 계정을 다룬다.

로컬에서 가입을 확인하려면 Docker를 켠 뒤 저장소 루트에서 `bash scripts/run-signup-local.sh`를 실행한다. Windows는 Git Bash, macOS는 터미널, Linux는 bash다. 같은 Swagger에서 가입한 뒤 로그인과 본인 조회까지 보려면 `bash scripts/run-login-local.sh`를 실행한다. 이미 가입한 계정만 확인할 때는 `bash scripts/run-login-local.sh --login-only`로 메일 설정 없이 실행한다. 준비물, 출력 주소, 종료와 재실행은 아래 실행 방법에 있다.

`GET /api/v1/terms`는 시행 중인 약관 기준정보와 HTML 주소(`contentUrl`)를 조회한다. 약관 HTML 게시는 후속이다. `POST /api/v1/auth/signup`은 확인 200의 일회용 증표가 있는 요청만 회원, 비밀번호 해시, 약관 동의를 한 트랜잭션으로 저장한다. 발송 201에는 증표가 없다. 닉네임은 서버가 만들어 응답에 넣는다. 요청·응답 예시는 `docs/email-signup-api-examples.md`에 있다. 공유 명세 확정은 팀 합의 전이다. `POST /api/v1/auth/login`은 가입 때 저장한 비밀번호 해시와 회원 상태를 확인한 뒤에만 RS256 JWT를 발급한다. `sub`는 회원 UUID다. 서명 키, 발급자, 대상, 유효 시간은 외부 설정 `JWT_PRIVATE_KEY`, `JWT_PUBLIC_KEY`, `JWT_ISSUER`, `JWT_AUDIENCE`, `JWT_ACCESS_TOKEN_TTL`이다. 개인키는 회원 서비스에만 둔다. 응답 본문은 공통 프로필이고 토큰은 넣지 않는다. 이 브랜치의 1차 연동은 로그인 200의 `Authorization` 응답 헤더에 `Bearer <accessToken>`을 둔다. 프론트는 그 값을 다음 요청의 `Authorization`에 그대로 보낸다. 쿠키는 쓰지 않고, Dev/Prod 키 기본값은 두지 않는다. 발급 설정이 없으면 성공 프로필을 반환하지 않는다. 본인 조회는 같은 `Authorization` 값으로 검증한다. 연동 메모는 `docs/email-login-access.md`다. `GET /api/v1/users/{userId}`는 검증된 회원 UUID와 경로 userId가 같을 때만 저장 프로필을 반환한다. `PATCH`·`DELETE /api/v1/users/{userId}`, 배송지, 정산 계좌도 로그인이 필요하고 경로의 회원 UUID가 토큰과 같아야 한다. 수정·탈퇴·배송지·정산 계좌는 아직 저장하거나 삭제하지 않는다. 다른 회원 리소스는 `403`/`4300`이고, 관리자 조회 거절은 `403`/`4301`이다. 403 코드 대역은 합의 전 임시 번호라 공유 명세에는 넣지 않는다. `GET /api/v1/admin/{userId}`는 관리자 권한 계약이 없어 열지 않는다. 토큰 없이 열리는 인증 경로는 `POST /api/v1/auth/signup`과 `POST /api/v1/auth/login`뿐이다. 소셜 가입·로그인, 비밀번호 변경·재설정은 열지 않는다. 비밀번호 재설정의 공개 범위는 재설정 증표와 함께 구현할 때 정한다. 소셜 가입과 소셜 로그인은 아직 저장하지 않는다. 로그아웃, 갱신, 가입 후 자동 로그인은 연결하지 않았다. `MAIL_HOST`가 있으면 SMTP로 인증번호를 보내고, 없으면 발송은 실패하고 챌린지는 롤백된다. Dev SMTP 값과 Config Client는 아직 없다. 회원 원장 엔티티는 `member` 테이블에 매핑한다.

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

저장소 루트에서 실행한다. Windows는 Git Bash, macOS는 터미널, Linux는 bash다. ZIP으로 받아 풀었다면 `.git`이 없어도 된다. 폴더 경로에 공백이 있어도 된다.

### 한 줄로 로컬 가입 테스트

가입 PR의 최신 브랜치 ZIP을 풀고 Docker를 켠다. 저장소 루트에서 아래 명령을 실행한다.

실행 전에 팀에서 안내받은 시연용 Gmail 발신 주소와 **해당 계정의 Google 앱 비밀번호**를 준비한다. 직접 발급하는 경우 [Google 계정에서 2단계 인증을 켠 뒤 앱 비밀번호를 생성한다](https://support.google.com/accounts/answer/185833?hl=ko). 터미널의 `발신 Gmail 주소`와 `Gmail 앱 비밀번호`에 각각 입력한다. 앱 비밀번호 입력은 화면에 표시되지 않는다.

```bash
bash scripts/run-signup-local.sh
```

준비되면 스크립트가 다음 주소를 출력한다.

- 백엔드 기본 URL: `http://127.0.0.1:18080`
- Swagger URL: `http://127.0.0.1:18080/swagger-ui.html`

`GET /api/v1/terms`의 실제 응답이 `200`이고 약관이 4건이면 로컬 DB 연결을 확인한 것이다. 이어서 [Swagger 가입 가이드](docs/email-signup-api-examples.md)의 발송 → 확인 → 최종 가입 순서로 진행한다. **세 요청의 `email`을 모두 같은 실제 수신 주소로 바꾼다.** 확인에는 받은 6자리 번호를, 최종 가입에는 확인 `200`의 `verificationToken`을 넣는다. 기본 시드의 필수 약관 ID 3개는 가입 예시에 들어 있다. 다른 약관 데이터가 적용된 환경에서는 약관 조회 응답의 필수 ID를 사용한다.

준비물:

| 구분 | 필요한 것 |
|---|---|
| 공통 | Java 17 이상, curl, 시연용 Gmail 발신 주소와 Google 앱 비밀번호, Gradle Wrapper(`gradlew`, `gradle/wrapper/gradle-wrapper.jar`, `gradle/wrapper/gradle-wrapper.properties`), `scripts/local-runtime-common.sh`, `docs/sql/member-schema.sql`, `docs/sql/email-verification-limit.sql` |
| Windows | Git Bash, Docker Desktop. 로그인 명령은 Git Bash의 OpenSSL |
| macOS | 터미널의 bash, Docker Desktop, 기본 `lsof`. 로그인 명령은 `genpkey`가 되는 OpenSSL 또는 LibreSSL |
| Linux | bash, Docker 엔진, `ss` 또는 `lsof`. 로그인 명령은 `openssl` 패키지 |

명령이 없으면 스크립트가 그 OS 기준으로 짧게 안내하고, 앱은 시작하지 않는다.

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

### 팀원 수동 테스트 (PR #11 배송지)

이 브랜치의 시작은 저장소 루트 `.env`와 `bootRun`이 아니다. Docker를 켠 뒤 Git Bash, macOS 터미널, Linux bash에서 아래를 실행한다. 스크립트가 로컬 테스트 MySQL `127.0.0.1:13306`과 앱 `127.0.0.1:18080`을 준비한다. 빈 테스트 DB에만 `docs/sql/member-schema.sql`과 `docs/sql/email-verification-limit.sql`을 적용하고, 테이블과 약관 시드가 있으면 SQL을 다시 넣지 않는다. 공유 Dev·Prod와 `127.0.0.1:3306`은 쓰지 않는다.

```bash
bash scripts/run-login-local.sh --login-only
```

메일 설정은 묻지 않는다. 터미널이 출력한 주소를 연다. 기본 Swagger는 `http://127.0.0.1:18080/swagger-ui.html`이다. 그 포트가 이미 쓰이면 스크립트가 주소를 보여주고 끝난다. 그 프로그램과 데이터는 지우지 않는다. Workbench는 Host `127.0.0.1`, Port `13306`, Schema `member`다. 비밀번호와 JWT는 문서에 적지 않는다. 재시작하면 이전 토큰은 쓸 수 없다.

이미 가입된 테스트 계정으로 로그인한다.

1. `POST /api/v1/auth/login`에 로컬 계정을 넣는다. 자리표시자 예:

```json
{
  "email": "existing.user@example.com",
  "password": "ExamplePass1!"
}
```

2. 기대는 `200`이다. 본문 `userId`를 복사한다. Response headers의 `authorization`에서 `Bearer` 뒤를 복사한다.
3. **Authorize**에는 그 토큰 문자열만 넣는다. `Bearer`는 붙이지 않는다.

배송지 순서는 등록 `201`, 목록 `200`에서 `addressId` 확인, 수정 `200`, 재조회, 기본이 아닌 주소 삭제 `204`, 목록에서 제외다. 경로는 Swagger 태그 **배송지**와 `docs/api-specification-fixed.csv`가 같다.

4. `POST /api/v1/users/{userId}/address`. Path `userId`는 로그인 본문 UUID다. 기대는 `201`이다.

```json
{
  "recipientName": "홍길동",
  "phoneNumber": "010-0000-0000",
  "addressLine": "서울시 중구 세종대로 110",
  "addressDetail": "1층",
  "postcode": "04524",
  "defaultAddress": true
}
```

5. `GET /api/v1/users/{userId}/address`. 기대는 `200` 배열이다. 방금 등록한 항목의 `addressId`를 복사한다. `defaultAddress`는 `true`다.
6. `PATCH /api/v1/users/{userId}/address/{addressId}`. 기대는 `200`이고 `addressDetail`은 `2층`이다. 보내지 않은 `recipientName`, `phoneNumber`, `addressLine`, `postcode`는 유지된다.

```json
{
  "addressDetail": "2층"
}
```

7. 목록 `GET`을 다시 실행한다. 기대는 `200`이고 그 `addressId`의 `addressDetail`이 `2층`이다.
8. 삭제가 `204`가 되려면 기본 배송지가 아닌 주소가 필요하다. 같은 회원으로 한 건을 더 등록한다. 기대는 `201`이다. 목록 `200`에서 이 항목의 `addressId`를 복사한다.

```json
{
  "recipientName": "김배송",
  "phoneNumber": "010-0000-0001",
  "addressLine": "서울시 중구 세종대로 110",
  "addressDetail": "별채",
  "postcode": "04524",
  "defaultAddress": false
}
```

9. 8번의 `addressId`로 `DELETE /api/v1/users/{userId}/address/{addressId}`. 기대는 `204`이고 본문은 없다.
10. 목록 `GET`. 기대는 `200`이고 8번 `addressId`는 없다. 4번의 기본 배송지는 남는다. Workbench `member.shipping_address`에서 지운 행은 `deleted_at`이 채워져 있고, 목록 응답에는 포함되지 않는다.

거절의 기대:

| 요청 | 기대 |
|---|---|
| 토큰 없이 등록·목록·수정·삭제 | `401`. 현재 응답 code는 `4103` |
| 유효한 토큰으로 다른 회원의 `userId` | `403`. 현재 응답 code는 `4300` |
| 본인 `userId`에 다른 회원의 `addressId` | `403`. 현재 응답 code는 `4300`. 그 주소의 값과 기본 여부는 유지 |
| 기본 배송지 `DELETE` | `400`, code `4014`. `deleted_at`은 비어 있고 목록에 남는다 |

Swagger 컨트롤러와 `docs/api-specification-fixed.csv`를 대조했다. 성공 경로·본문 필드·상태는 같다. 등록 `POST /api/v1/users/{userId}/address` `201`, 목록 `GET` 같은 경로 `200`, 수정 `PATCH /api/v1/users/{userId}/address/{addressId}` `200`, 삭제 `DELETE` 같은 경로 `204`. 요청 필드는 `recipientName`, `phoneNumber`, `addressLine`, `addressDetail`, `postcode`, `defaultAddress`다. 응답에는 `addressId`, `userId`가 더 있다. CSV 수정 비고의 400은 입력 오류 또는 기본 배송지 해제이고, 삭제 비고의 기본 배송지는 400이다. 내부 번호 `4014`, `4015`, `4000`은 CSV 비고에 없다.

아래 둘은 현재 구현이다. 합의된 계약이 아니며, 이번 작업에서 응답 코드는 바꾸지 않았다.

- 현재 기본 배송지에 `defaultAddress: false`를 보내면 `400`, code `4015`다. 스키마는 활성 기본 배송지 0건을 허용한다.
- 없는 `addressId`는 `400`, code `4000`이다. 404 코드 대역이 없어 기존 400을 쓴다.

#### 검증 기록

| 구분 | 결과 |
|---|---|
| 자동 테스트 | `AddressServiceTest` 7건, `AddressAccessTest` 3건, `RequestDtoBindingTest` 6건, `UserServiceApplicationTests` 1건 통과. 등록·수정·삭제, 미인증 `401`, 타인 `403`, 다른 회원 `addressId` 거절, 기본 배송지 삭제 `400`/`4014`, 거절 후 값 유지 |
| MySQL | `./gradlew localMysqlTest --tests AddressLocalMysqlTest` 3건 통과. 대상은 `127.0.0.1:13306` 스키마 `member`. 이번 픽스처만 지웠다 |
| 수동 Swagger | 이번 확인에서 실행하지 않음 |
| 미검증 | 신규 가입 `201`, 팀원 PC 재현, 실제 Dev 배포 |

### 한 줄로 로컬 로그인 테스트

Docker를 켠 뒤 저장소 루트에서 실행한다. Windows는 Git Bash, macOS는 터미널, Linux는 bash다. `.git`이 없어도 되고, 경로에 공백이 있어도 된다. 테스트 MySQL 준비는 가입 명령과 같은 `scripts/local-runtime-common.sh`를 쓴다. 준비물은 위의 가입 명령과 같다.

```bash
bash scripts/run-login-local.sh
```

이미 이 테스트 DB에 가입한 계정으로 로그인만 확인할 때는 메일 설정을 묻지 않는다.

```bash
bash scripts/run-login-local.sh --login-only
```

준비되면 백엔드 `http://127.0.0.1:18080`, Swagger `http://127.0.0.1:18080/swagger-ui.html`을 출력한다. MySQL은 `127.0.0.1:13306`이다. 앱과 DB는 로컬 주소로만 연다. 그 포트가 이미 쓰이면 스크립트가 주소와 끄는 방법을 보여주고, 그 프로그램과 데이터는 지우지 않는다.

이 명령은 로그인 모드에서만 테스트용 RS256 키를 만든다. 개인키는 PKCS#8 PEM(`BEGIN PRIVATE KEY`), 공개키는 X.509 PEM(`BEGIN PUBLIC KEY`)이다. `JWT_PRIVATE_KEY`, `JWT_PUBLIC_KEY`, `JWT_ISSUER`(`http://127.0.0.1:18080`), `JWT_AUDIENCE`(`respark-local`), `JWT_ACCESS_TOKEN_TTL`(`PT30M`)은 그 실행의 앱 프로세스에만 넘긴다. 키와 Gmail 앱 비밀번호는 화면, 로그, 저장소에 남기지 않는다. OpenSSL이 없으면 앱을 시작하기 전에 그 OS의 설치 방법을 안내한다. 재시작하면 키가 바뀌므로 이전 로컬 토큰은 쓸 수 없다.

팀원 Mac에서 이 명령을 확인할 때는 약관 `200`에서 끝내지 않는다. `--login-only` 없이 `bash scripts/run-login-local.sh`를 실행하고, 아래 **Mac에서 실메일로 신규 가입·로그인**까지 본다. 발신 Gmail 주소와 앱 비밀번호는 터미널에 직접 입력한다. 받은 인증번호는 Swagger에 직접 넣는다.

Swagger에서 확인하는 순서는 아래다. 자세한 헤더 구분은 `docs/email-login-access.md`에 있다.

1. 테스트 계정이 없으면 위의 가입 명령으로 만들고, 있으면 그 계정을 쓴다. 가입 `201`은 계정 생성이다. 로그인 토큰은 주지 않는다.
2. `POST /api/v1/auth/login`이 `200`인지 본다.
3. Server response의 `Authorization` 헤더와 본문 `userId`를 확인한다.
4. Swagger Authorize에는 `Bearer`를 뺀 토큰 문자열만 넣는다. 그 `userId`로 `GET /api/v1/users/{userId}`를 실행하면 `200`이다.
5. 토큰 없이 조회하면 `401`이다. 유효한 토큰으로 다른 회원 UUID를 조회하면 `403`이다.

curl과 프론트의 `Authorization` 헤더에는 `Bearer`를 한 번만 붙인다. 자동 로그인, 갱신, 로그아웃은 이번 범위가 아니다. 종료는 Ctrl+C다. 앱만 멈추고 MySQL과 회원 데이터는 남는다.

### 팀원 수동 테스트 (PR #7 로그인)

이 절은 머지된 로그인 절차다. 배송지 저장 확인은 그 다음 절이다. 프론트 `/login`의 실제 JWT 연동과 Gateway 로컬 오버라이드 통과는 아래 **PR #7 단독과 구분**에 적어 두었다.

#### 공통 준비

| 항목 | 값 |
|---|---|
| 브랜치 | `feature/9-shippingAddress` |
| 셸 | Windows Git Bash, macOS 터미널, Linux bash. 저장소 루트에서 실행 |
| 기존 계정만 | `bash scripts/run-login-local.sh --login-only` |
| 신규 가입 포함 | `bash scripts/run-login-local.sh` (Gmail 입력) |
| Docker | Windows·macOS는 Desktop, Linux는 엔진. 스크립트가 `user-signup-mysql` 준비 |
| 앱 | `http://127.0.0.1:18080` |
| Swagger | `http://127.0.0.1:18080/swagger-ui.html` |
| Workbench 호스트·포트·스키마 | `127.0.0.1` / `13306` / `member` |


팀 수동 기동의 `member-mysql`(`127.0.0.1:3306`)과 다르다. 한 줄 스크립트는 `13306`이다. 비밀번호는 Workbench에 직접 넣고 문서·채팅에 적지 않는다.

#### A. 기존 계정으로 로그인만 (`--login-only`)

1. 저장소 루트를 연다. Docker를 켠다. Windows는 Git Bash, macOS는 터미널, Linux는 bash다.
2. `bash scripts/run-login-local.sh --login-only`를 실행한다. 메일 설정을 묻지 않는다.
3. 터미널에 앱·Swagger 주소가 나오면 브라우저로 Swagger를 연다.
4. 태그 **인증** → `POST /api/v1/auth/login` → **Try it out**.
5. Request body 예시를 로컬에 이미 있는 계정으로 바꾼다. 자리표시자 예:

```json
{
  "email": "existing.user@example.com",
  "password": "ExamplePass1!"
}
```

6. **Execute**. 기대: HTTP `200`.
7. 응답 **본문**의 `userId`(회원 UUID)를 복사한다.
8. 같은 응답 블록의 **Response headers**에서 `authorization: Bearer ...`를 찾는다. 본문에는 토큰이 없다.
9. 화면 상단 **Authorize** → Value에 `Bearer`를 **뺀** JWT 문자열만 넣고 **Authorize** → **Close**.
10. 태그 **회원** → `GET /api/v1/users/{userId}` → **Try it out**. Path의 `userId`에 로그인 본문의 UUID를 넣는다. JWT와 UUID를 바꾸어 넣으면 `401`이 난다.
11. **Execute**. 기대: `200`, `status`는 `ACTIVE`.
12. Authorize를 비우거나 토큰 없이 같은 GET을 다시 실행한다. 기대: `401`.
13. 유효 토큰을 넣은 채 Path `userId`만 다른 UUID로 바꾼다. 기대: `403`.
14. Workbench에서 `member` 스키마 → 테이블 `member` → `member_uuid`가 로그인 `userId`인 행을 연다. 이메일·닉네임·상태가 응답과 같은지 본다. 비밀번호·토큰은 보지 않는다.

#### B. 새 계정으로 처음부터 (SMTP)

1. 저장소 루트에서 `bash scripts/run-login-local.sh`를 실행한다( `--login-only` 없음).
2. 터미널의 `발신 Gmail 주소`와 `Gmail 앱 비밀번호`에 시연용 발신 계정만 직접 입력한다. 앱 비밀번호는 화면에 안 보인다. 문서에 적지 않는다.
3. 앱이 뜨면 프론트가 있으면 `USER_API_URL=http://127.0.0.1:18080`로 프론트를 띄운 뒤 `/signup`에서 수신 이메일로 인증번호 요청·확인 → 가입을 진행한다. 기대: 가입 `201`.
4. 프론트가 없으면 [Swagger 가입 가이드](docs/email-signup-api-examples.md)의 발송 → 확인 → 가입 순서를 따른다. 세 요청의 `email`은 같은 수신 주소다.
5. Workbench `member.member`에서 새 `member_uuid` 행이 생겼는지 확인한다.
6. 이어서 **A**의 4~13과 같이 로그인 `200` → Authorize → 본인 GET `200` → 미인증 `401` → 타인 `403`을 확인한다.

#### C. Mac에서 실메일로 신규 가입·로그인

팀원 Mac의 확인 목표는 약관 `200`이 아니다. 실제 Gmail 수신, 인증 확인 `200`, 신규 가입 `201`, 방금 가입한 계정으로 로그인 `200`과 `Bearer`, 본인 조회 `200`까지다. `--login-only`는 쓰지 않는다.

1. macOS 터미널에서 저장소 루트를 연다. Docker Desktop을 켠다.
2. `bash scripts/run-login-local.sh`를 실행한다.
3. 터미널의 `발신 Gmail 주소`와 `Gmail 앱 비밀번호`에 시연용 발신 계정만 직접 입력한다. 앱 비밀번호는 화면에 보이지 않는다. 주소, 앱 비밀번호, 인증번호, 토큰은 문서와 채팅에 적지 않는다.
4. 터미널에 앱·Swagger 주소가 나오면 `http://127.0.0.1:18080/swagger-ui.html`을 연다.
5. 태그 **이메일 인증** → `POST /api/v1/email/verifications` → 예시 `1. 인증번호 발송`. `email`은 메일을 받을 실제 주소, `purpose`는 `SIGNUP`이다. **Execute**. 기대: `201`. 이 응답에는 `verificationToken`이 없다.
6. 그 주소의 Gmail 수신함에서 6자리 인증번호를 확인한다.
7. 같은 API에서 예시 `2. 인증번호 확인`을 고른다. `email`은 5번과 같고, `verificationCode`만 받은 번호로 Swagger에 직접 넣는다. **Execute**. 기대: `200`. `verificationToken`을 복사한다.
8. 태그 **인증** → `POST /api/v1/auth/signup` → 예시 `3. 최종 가입`. `email`은 같은 수신 주소다. `verificationToken`은 7번의 확인 `200` 값으로 바꾼다. **Execute**. 기대: `201`. 가입 응답에는 로그인 토큰이 없다. 요청 본문 예시는 [Swagger 가입 가이드](docs/email-signup-api-examples.md)를 본다.
9. `POST /api/v1/auth/login`에 방금 가입한 `email`과 비밀번호를 넣는다. **Execute**. 기대: `200`. Response headers의 `authorization: Bearer ...`와 본문 `userId`를 확인한다. 본문에는 토큰이 없다.
10. **Authorize**에는 `Bearer`를 뺀 JWT 문자열만 넣는다. `GET /api/v1/users/{userId}`의 Path `userId`는 로그인 본문의 UUID다. **Execute**. 기대: `200`, `status`는 `ACTIVE`.

#### PR #7 단독과 구분

| 확인 | 이 PR 단독 | 비고 |
|---|---|---|
| Swagger 로그인·본인 GET·401·403 | 재현 가능 | 위 A/B |
| 프론트 `/login` → `POST /api/v1/auth/login` | 이 PR만으로 보장하지 않음 | 프론트는 로컬 `TEST_ACCOUNT` 목업일 수 있음 |
| Gateway 로컬 오버라이드(`Path=/api/v1/**` → `18080`) | 팀 기본 Gateway와 다름 | 통합 검증용. 팀 기본 라우트 통과로 기록하지 않음 |

#### 실제 통과 기록

| 구분 | 상태 |
|---|---|
| PR 단독 배송지 | 등록·목록·수정·삭제·401·403은 자동 테스트로 확인. Swagger 수동은 이번 확인에서 실행하지 않음 |
| 로컬 통합본 | 이전 통합 worktree 기록과 구분. 이번 PR HEAD에 인가와 수정·삭제를 넣음 |
| 아직 미검증 | 가입 201, 팀원 PC 재현, 실제 Dev 배포, Swagger 수동 클릭 |
| Mac 실메일·신규 가입·로그인 | 팀원 Mac 실메일·신규 가입·로그인 확인 대기 |

### 수동 실행 (참고)

아래는 스크립트 없이 직접 띄울 때의 참고다. 위 한 줄 명령과 컨테이너, 포트가 다르다. `.git`이 있는 저장소에서 수동 실행할 때 브랜치를 확인한다.

bash에서 저장소 루트를 연다. Windows는 Git Bash, macOS는 터미널, Linux는 bash다. 가입 브랜치인지 먼저 확인한다.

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

로컬 DB 프로필은 `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`를 읽는다. URL 기본값은 `jdbc:mysql://localhost:3306/member`이고, 사용자 기본값은 `root`다. 비밀번호 기본값은 없다. SMTP는 `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM`, `MAIL_SMTP_STARTTLS`를 읽는다. 호스트가 없으면 메일을 보내지 않는다. 계정을 사용하는 SMTP는 `MAIL_SMTP_STARTTLS=true`가 필수다. 값이 없거나 `true`가 아니면 애플리케이션이 기동하지 않는다. 시작 명령은 `MAIL_HOST=smtp.gmail.com`, `MAIL_PORT=587`, `MAIL_SMTP_STARTTLS=true`를 쓰고, `MAIL_FROM`은 `MAIL_USERNAME`과 같은 발신 주소다. 인증번호는 발송 요청에 입력한 주소의 실제 이메일함에서 확인한다. 로그인 JWT는 `JWT_PRIVATE_KEY`, `JWT_PUBLIC_KEY`, `JWT_ISSUER`, `JWT_AUDIENCE`, `JWT_ACCESS_TOKEN_TTL`이 모두 있을 때만 발급·검증한다. 개인키는 PKCS#8 PEM, 공개키는 X.509 PEM이다. 줄바꿈은 `\n`으로 한 줄에 넣어도 된다. 하나라도 없으면 로그인 성공으로 응답하지 않는다. 발급되면 로그인 200의 `Authorization` 응답 헤더로 전달한다. 예시는 `.env.example`에 있다. 로컬 한 줄 명령은 이 값을 그 실행의 앱 프로세스에만 만든다. Dev 환경의 실제 SMTP 값, JWT 키, Config Client 연결은 아직 없다.

배포 워크플로는 Dev DB Secret `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`와 Prod DB Secret `DB_URL_PROD`, `DB_USERNAME_PROD`, `DB_PASSWORD_PROD`를 컨테이너에 넘긴다. Docker Hub와 Prod SSH는 Organization Secret `DOCKER_USERNAME`, `DOCKER_PASSWORD`, `HOST_EC2`, `EC2_KEY`를 사용한다.

Secret 값은 이 문서와 소스에 적지 않는다. `prod` 프로필은 아직 데이터소스를 켜지 않는다.

## 배포

`Deploy-Dev` job은 워크플로에서 주석 처리되어 있다. `develop` 머지만으로 Dev 자동 배포를 기대할 수 없다. `main` 머지 시 `Deploy-Prod`는 활성이다. `prod` 프로필은 데이터소스를 켜지 않으므로 Prod DB 연결은 별도 배포 작업이다. 이미지는 `user-service`다. 절차 문서는 `docs/cicd-log-guide.md`다. 가이드의 Dev 배포 설명은 주석 처리된 job과 다르다.
