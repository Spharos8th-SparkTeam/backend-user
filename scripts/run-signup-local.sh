#!/usr/bin/env bash
# 로컬 가입 확인 전용이다. Dockerfile, GitHub Actions, 기본 프로필, Dev·Prod 설정에는 연결하지 않는다.

set -eu

if [[ "${BASH_SOURCE[0]}" != "$0" ]]; then
    echo "이 스크립트는 source 하지 말고 bash로 실행하세요." >&2
    return 1
fi

LABEL_KEY="com.spark.user.signup-local"
MYSQL_NAME="user-signup-mysql"
MYSQL_VOLUME="user-signup-mysql-data"
MAILPIT_NAME="user-signup-mailpit"
MYSQL_PORT="13306"
SMTP_PORT="11025"
MAILPIT_UI_PORT="18025"
APP_PORT="18080"

SOURCE="${BASH_SOURCE[0]}"
while [[ -L "$SOURCE" ]]; do
    DIR="$(cd -P "$(dirname "$SOURCE")" && pwd)"
    SOURCE="$(readlink "$SOURCE")"
    [[ "$SOURCE" != /* ]] && SOURCE="${DIR}/${SOURCE}"
done
SCRIPT_DIR="$(cd -P "$(dirname "$SOURCE")" && pwd)"
ROOT="$(cd -P "${SCRIPT_DIR}/.." && pwd)"
LOCAL_DIR="${ROOT}/scripts/.local"
PASSWORD_FILE="${LOCAL_DIR}/mysql-password"
LOG_FILE="${LOCAL_DIR}/boot.log"

APP_PID=""
TAIL_PID=""
STOPPING="0"
PASS=""

die() {
    echo "$1" >&2
    exit 1
}

docker_cli() {
    MSYS_NO_PATHCONV=1 command docker "$@"
}

on_exit() {
    local code=$?
    if [[ "$STOPPING" == "1" ]]; then
        return
    fi
    STOPPING="1"
    trap - EXIT INT TERM
    if [[ -n "$TAIL_PID" ]]; then
        kill "$TAIL_PID" >/dev/null 2>&1 || true
    fi
    if [[ -n "$APP_PID" ]]; then
        if command -v taskkill >/dev/null 2>&1; then
            taskkill //F //T //PID "$APP_PID" >/dev/null 2>&1 || true
        else
            kill "$APP_PID" >/dev/null 2>&1 || true
        fi
        wait "$APP_PID" >/dev/null 2>&1 || true
    fi
    if docker_cli container inspect "$MYSQL_NAME" >/dev/null 2>&1; then
        docker_cli exec "$MYSQL_NAME" rm -f /tmp/signup-client.cnf >/dev/null 2>&1 || true
    fi
    exit "$code"
}
trap on_exit EXIT INT TERM

require_file() {
    local relative="$1"
    if [[ ! -f "${ROOT}/${relative}" ]]; then
        die "필요한 파일이 없습니다: ${relative}. ZIP은 저장소 루트가 보이게 풀어야 합니다."
    fi
}

port_listening() {
    local port="$1"
    netstat -ano | tr -d '\r' | grep -E "[:.]${port}[[:space:]].*(LISTENING|수신 대기)" >/dev/null 2>&1
}

container_running() {
    local name="$1"
    local running
    running="$(docker_cli inspect -f '{{.State.Running}}' "$name" 2>/dev/null | tr -d '\r' || true)"
    [[ "$running" == "true" ]]
}

assert_label() {
    local kind="$1"
    local name="$2"
    local expected="$3"
    local actual=""
    if [[ "$kind" == "container" ]]; then
        actual="$(docker_cli inspect -f "{{index .Config.Labels \"${LABEL_KEY}\"}}" "$name" | tr -d '\r')"
    else
        actual="$(docker_cli volume inspect -f "{{index .Labels \"${LABEL_KEY}\"}}" "$name" | tr -d '\r')"
    fi
    if [[ "$actual" != "$expected" ]]; then
        die "${kind} ${name} 은 이미 있지만 이 스크립트가 만든 자원이 아닙니다. 변경하지 않고 종료합니다."
    fi
}

assert_published() {
    local name="$1"
    local container_port="$2"
    local expected="$3"
    local published
    published="$(docker_cli port "$name" "$container_port" 2>/dev/null | tr -d '\r' | head -n 1)"
    if [[ "$published" != "$expected" ]]; then
        die "컨테이너 ${name} 의 포트가 ${expected} 가 아닙니다. 컨테이너는 변경하지 않고 종료합니다."
    fi
}

require_port_free() {
    local port="$1"
    local purpose="$2"
    if port_listening "$port"; then
        die "127.0.0.1:${port} (${purpose}) 을 다른 프로그램이 사용 중입니다. 그 프로그램은 종료하지 않고 스크립트만 끝냅니다."
    fi
}

ensure_password_file() {
    local volume_exists="$1"
    mkdir -p "$LOCAL_DIR"
    if [[ -f "$PASSWORD_FILE" ]]; then
        PASS="$(tr -d '\r\n' < "$PASSWORD_FILE")"
        if [[ -z "$PASS" ]]; then
            die "로컬 테스트 비밀번호 파일이 비어 있습니다. 볼륨은 변경하지 않고 종료합니다."
        fi
        return
    fi
    if [[ "$volume_exists" == "yes" ]]; then
        die "이 스크립트가 만든 MySQL 볼륨은 있지만 scripts/.local/mysql-password 가 없습니다. 데이터는 지우지 않고 종료합니다."
    fi
    PASS="$(od -An -N18 -tx1 /dev/urandom | tr -d ' \r\n')"
    if [[ "${#PASS}" -lt 16 ]]; then
        die "로컬 테스트 비밀번호를 만들지 못했습니다."
    fi
    umask 077
    printf '%s' "$PASS" > "$PASSWORD_FILE"
    echo "로컬 테스트용 MySQL 비밀번호를 scripts/.local/mysql-password 에 저장했습니다. 값은 출력하지 않습니다."
}

write_client_cnf() {
    docker_cli exec -i "$MYSQL_NAME" sh -c 'umask 077; cat > /tmp/signup-client.cnf' <<EOF
[client]
user=root
password=${PASS}
EOF
}

mysql_query() {
    docker_cli exec "$MYSQL_NAME" mysql \
        --defaults-extra-file=/tmp/signup-client.cnf \
        --default-character-set=utf8mb4 \
        --connect-timeout=5 \
        -N -B -e "$1"
}

trim() {
    local value="$1"
    value="${value//$'\r'/}"
    value="${value//$'\n'/}"
    printf '%s' "$value"
}

wait_for_mysql() {
    local i
    echo "MySQL이 접속을 받을 때까지 기다립니다."
    for i in $(seq 1 60); do
        if write_client_cnf >/dev/null 2>&1 && mysql_query "SELECT 1" >/dev/null 2>&1; then
            echo "MySQL 접속을 확인했습니다. 호스트 포트는 ${MYSQL_PORT} 입니다."
            return 0
        fi
        sleep 3
    done
    die "테스트 MySQL에 접속하지 못했습니다. 컨테이너와 볼륨은 그대로 두고 종료합니다. Docker Desktop을 확인한 뒤 같은 명령을 다시 실행하세요."
}

table_exists() {
    local schema="$1"
    local table="$2"
    local found
    found="$(trim "$(mysql_query "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='${schema}' AND table_name='${table}' AND table_type='BASE TABLE'")")"
    [[ "$found" == "1" ]]
}

apply_schema_if_needed() {
    local member_count query_count missing="" seed_problem="" actual expected
    local required_member=(
        member
        member_credential
        member_social_account
        shipping_address
        payout_account
        terms_document
        member_terms_agreement
        email_challenge
        login_history
        withdrawal_vault
        email_verification_limit
    )
    local table
    member_count="$(trim "$(mysql_query "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='member' AND table_type='BASE TABLE'")")"
    query_count="$(trim "$(mysql_query "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='member_query' AND table_type='BASE TABLE'")")"
    if [[ "$member_count" == "0" && "$query_count" == "0" ]]; then
        echo "빈 테스트 DB에 docs/sql/member-schema.sql 을 적용합니다."
        docker_cli exec -i "$MYSQL_NAME" mysql \
            --defaults-extra-file=/tmp/signup-client.cnf \
            --default-character-set=utf8mb4 < "${ROOT}/docs/sql/member-schema.sql"
        echo "이어서 docs/sql/email-verification-limit.sql 을 적용합니다."
        docker_cli exec -i "$MYSQL_NAME" mysql \
            --defaults-extra-file=/tmp/signup-client.cnf \
            --default-character-set=utf8mb4 < "${ROOT}/docs/sql/email-verification-limit.sql"
    fi
    for table in "${required_member[@]}"; do
        if ! table_exists member "$table"; then
            missing="${missing}- member.${table}"$'\n'
        fi
    done
    if ! table_exists member_query profile_card; then
        missing="${missing}- member_query.profile_card"$'\n'
    fi
    if table_exists member terms_document; then
        actual="$(mysql_query "SELECT terms_code, required_flag FROM member.terms_document ORDER BY terms_code, terms_uuid" | tr -d '\r' | sed 's/[[:space:]]\+/ /g')"
        expected=$'MARKETING 0\nPAYMENT 1\nPRIVACY 1\nSERVICE 1'
        if [[ "$actual" != "$expected" ]]; then
            seed_problem="현재 약관 시드:"$'\n'"${actual:-없음}"$'\n'"기대: SERVICE 1, PRIVACY 1, PAYMENT 1, MARKETING 0. 총 4건."
        fi
    else
        seed_problem="terms_document 가 없어 약관 시드를 확인하지 못했습니다. 기대는 SERVICE, PRIVACY, PAYMENT 필수와 MARKETING 선택, 총 4건입니다."
    fi
    if [[ -n "$missing" || -n "$seed_problem" ]]; then
        echo "테스트 DB가 일부만 적용되어 있거나 약관 시드가 기대와 다릅니다. 데이터를 지우거나 다시 초기화하지 않고 종료합니다." >&2
        if [[ -n "$missing" ]]; then
            echo "없는 테이블:" >&2
            printf '%s' "$missing" >&2
        fi
        if [[ -n "$seed_problem" ]]; then
            echo "$seed_problem" >&2
        fi
        exit 1
    fi
    if [[ "$member_count" == "0" && "$query_count" == "0" ]]; then
        echo "스키마와 약관 시드 4건을 확인했습니다."
    else
        echo "기존 테스트 DB의 테이블과 약관 시드가 정상입니다. 데이터를 그대로 사용합니다."
    fi
}

start_mysql() {
    local volume_exists="no"
    local host_path
    if docker_cli container inspect "$MYSQL_NAME" >/dev/null 2>&1; then
        assert_label container "$MYSQL_NAME" mysql
        assert_published "$MYSQL_NAME" 3306 "127.0.0.1:${MYSQL_PORT}"
    fi
    if docker_cli volume inspect "$MYSQL_VOLUME" >/dev/null 2>&1; then
        assert_label volume "$MYSQL_VOLUME" mysql
        volume_exists="yes"
    fi
    ensure_password_file "$volume_exists"
    if ! container_running "$MYSQL_NAME"; then
        require_port_free "$MYSQL_PORT" "테스트 MySQL"
    fi
    if [[ "$volume_exists" == "no" ]]; then
        docker_cli volume create --label "${LABEL_KEY}=mysql" "$MYSQL_VOLUME" >/dev/null
    fi
    if docker_cli container inspect "$MYSQL_NAME" >/dev/null 2>&1; then
        if container_running "$MYSQL_NAME"; then
            echo "테스트 MySQL 컨테이너를 재사용합니다."
        else
            echo "멈춰 있던 테스트 MySQL 컨테이너를 시작합니다."
            docker_cli start "$MYSQL_NAME" >/dev/null
        fi
        return
    fi
    host_path="$(cygpath -m "$PASSWORD_FILE")"
    echo "테스트 MySQL 컨테이너를 만듭니다."
    if ! docker_cli run -d \
        --name "$MYSQL_NAME" \
        --label "${LABEL_KEY}=mysql" \
        -p "127.0.0.1:${MYSQL_PORT}:3306" \
        -v "${MYSQL_VOLUME}:/var/lib/mysql" \
        -v "${host_path}:/run/secrets/mysql-root:ro" \
        -e MYSQL_ROOT_PASSWORD_FILE=/run/secrets/mysql-root \
        -e MYSQL_DATABASE=member \
        mysql:8.0 \
        --character-set-server=utf8mb4 \
        --collation-server=utf8mb4_0900_ai_ci >/dev/null; then
        die "테스트 MySQL 컨테이너를 만들지 못했습니다. 다른 컨테이너는 변경하지 않았습니다."
    fi
}

start_mailpit() {
    if docker_cli container inspect "$MAILPIT_NAME" >/dev/null 2>&1; then
        assert_label container "$MAILPIT_NAME" mailpit
        assert_published "$MAILPIT_NAME" 1025 "127.0.0.1:${SMTP_PORT}"
        assert_published "$MAILPIT_NAME" 8025 "127.0.0.1:${MAILPIT_UI_PORT}"
        if container_running "$MAILPIT_NAME"; then
            echo "테스트 Mailpit 컨테이너를 재사용합니다."
            return
        fi
        require_port_free "$SMTP_PORT" "테스트 SMTP"
        require_port_free "$MAILPIT_UI_PORT" "Mailpit 수신함 화면"
        echo "멈춰 있던 테스트 Mailpit 컨테이너를 시작합니다."
        docker_cli start "$MAILPIT_NAME" >/dev/null
        return
    fi
    require_port_free "$SMTP_PORT" "테스트 SMTP"
    require_port_free "$MAILPIT_UI_PORT" "Mailpit 수신함 화면"
    echo "테스트 Mailpit 컨테이너를 만듭니다."
    if ! docker_cli run -d \
        --name "$MAILPIT_NAME" \
        --label "${LABEL_KEY}=mailpit" \
        -p "127.0.0.1:${SMTP_PORT}:1025" \
        -p "127.0.0.1:${MAILPIT_UI_PORT}:8025" \
        axllent/mailpit >/dev/null; then
        die "테스트 Mailpit 컨테이너를 만들지 못했습니다. 다른 컨테이너는 변경하지 않았습니다."
    fi
}

wait_for_mailpit() {
    local i
    echo "Mailpit 수신함이 열릴 때까지 기다립니다."
    for i in $(seq 1 30); do
        if curl -fsS --max-time 2 "http://127.0.0.1:${MAILPIT_UI_PORT}/" >/dev/null 2>&1; then
            echo "Mailpit를 확인했습니다. SMTP 포트는 ${SMTP_PORT} 이고 수신함 화면 포트는 ${MAILPIT_UI_PORT} 입니다."
            return 0
        fi
        sleep 1
    done
    die "Mailpit 수신함에 접속하지 못했습니다. 컨테이너는 변경하지 않고 종료합니다."
}

start_app() {
    local i ready="0"
    require_port_free "$APP_PORT" "회원 앱"
    mkdir -p "$LOCAL_DIR"
    : > "$LOG_FILE"
    cd "$ROOT"
    # 부모 환경의 배포용 DB 값이 있어도 이 프로세스만 로컬 테스트 DB를 본다. 값은 출력하지 않는다.
    export DB_URL="jdbc:mysql://127.0.0.1:${MYSQL_PORT}/member"
    export DB_USERNAME="root"
    export DB_PASSWORD="$PASS"
    export SPRING_DATASOURCE_URL="$DB_URL"
    export SPRING_DATASOURCE_USERNAME="$DB_USERNAME"
    export SPRING_DATASOURCE_PASSWORD="$PASS"
    export MAIL_HOST="127.0.0.1"
    export MAIL_PORT="$SMTP_PORT"
    export MAIL_USERNAME=""
    export MAIL_PASSWORD=""
    export MAIL_FROM="noreply@example.com"
    export MAIL_SMTP_STARTTLS="false"
    export SERVER_PORT="$APP_PORT"
    export SPRING_PROFILES_ACTIVE="local"
    echo "회원 앱을 local 프로필로 시작합니다. 로그: scripts/.local/boot.log"
    bash "$ROOT/gradlew" --no-daemon --console=plain bootRun --args="--spring.profiles.active=local" \
        >"$LOG_FILE" 2>&1 &
    APP_PID="$!"
    for i in $(seq 1 120); do
        if ! kill -0 "$APP_PID" >/dev/null 2>&1; then
            echo "회원 앱이 준비되기 전에 종료되었습니다. 마지막 로그:" >&2
            tail -n 40 "$LOG_FILE" >&2 || true
            exit 1
        fi
        if curl -fsS --max-time 3 "http://127.0.0.1:${APP_PORT}/api/v1/terms" >/dev/null 2>&1; then
            ready="1"
            break
        fi
        if (( i % 10 == 0 )); then
            echo "회원 앱 준비 대기 중..."
        fi
        sleep 3
    done
    if [[ "$ready" != "1" ]]; then
        echo "회원 앱이 시간 안에 준비되지 않았습니다. 마지막 로그:" >&2
        tail -n 40 "$LOG_FILE" >&2 || true
        exit 1
    fi
    cat <<EOF

회원 앱이 준비되었습니다.
백엔드 기본 URL: http://127.0.0.1:${APP_PORT}
Swagger URL: http://127.0.0.1:${APP_PORT}/swagger-ui.html
Mailpit 수신함 URL: http://127.0.0.1:${MAILPIT_UI_PORT}
SMTP 포트: ${SMTP_PORT} (앱이 인증번호를 보내는 포트)
수신함 화면 포트: ${MAILPIT_UI_PORT} (브라우저로 메일을 보는 포트)

첫 확인은 Swagger의 GET /api/v1/terms 입니다. Example Value가 아니라 Execute 뒤 Server response가 200이고 약관 4건이어야 합니다.
이어서 docs/email-signup-api-examples.md 의 발송, 확인, 가입 순서를 따르면 됩니다.
종료는 Ctrl+C 입니다. 앱만 멈추고 MySQL, Mailpit, 회원 데이터는 유지됩니다.
EOF
    tail -n 0 -f "$LOG_FILE" &
    TAIL_PID="$!"
    wait "$APP_PID"
}

if ! command -v cygpath >/dev/null 2>&1; then
    die "이 스크립트는 Windows Git Bash에서 실행합니다. PowerShell이나 WSL이 아니라 Git Bash를 여세요."
fi
if ! command -v docker >/dev/null 2>&1; then
    die "Docker가 설치되어 있지 않습니다. Docker Desktop을 설치한 뒤 다시 실행하세요."
fi
if ! docker_cli info >/dev/null 2>&1; then
    die "Docker Desktop이 꺼져 있거나 아직 준비되지 않았습니다. Docker Desktop을 켠 뒤 다시 실행하세요."
fi
if ! command -v java >/dev/null 2>&1; then
    die "Java가 없습니다. Temurin 17 이상을 설치하고 PATH에 넣은 뒤 다시 실행하세요."
fi
JAVA_LINE="$(java -version 2>&1 | tr -d '\r' | head -n 1)"
if [[ "$JAVA_LINE" =~ \"([0-9]+) ]]; then
    JAVA_MAJOR="${BASH_REMATCH[1]}"
    if (( JAVA_MAJOR < 17 )); then
        die "Java 17 이상이 필요합니다. 현재: ${JAVA_LINE}. Temurin 17 이상을 설치한 뒤 다시 실행하세요."
    fi
else
    die "Java 버전을 확인하지 못했습니다. Java 17 이상을 설치하고 PATH에 넣은 뒤 다시 실행하세요."
fi
if ! command -v curl >/dev/null 2>&1; then
    die "curl이 없습니다. Git Bash에 포함된 curl을 PATH에서 사용할 수 있게 한 뒤 다시 실행하세요."
fi
require_file "gradlew"
require_file "gradle/wrapper/gradle-wrapper.jar"
require_file "gradle/wrapper/gradle-wrapper.properties"
require_file "docs/sql/member-schema.sql"
require_file "docs/sql/email-verification-limit.sql"

start_mailpit
start_mysql
wait_for_mysql
apply_schema_if_needed
wait_for_mailpit
start_app
