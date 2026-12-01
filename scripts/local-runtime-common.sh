#!/usr/bin/env bash
# 가입·로그인 로컬 실행이 함께 쓰는 테스트 MySQL 준비다. 직접 실행하지 않는다.
# Windows Git Bash, macOS 터미널, Linux bash에서 같은 명령으로 실행한다.
# cygpath, MSYS 경로 변환, taskkill은 Windows에서만 쓴다.
# Dockerfile, GitHub Actions, 기본 프로필, Dev·Prod 설정에는 연결하지 않는다.

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
    echo "이 파일은 직접 실행하지 않습니다. bash scripts/run-signup-local.sh 또는 bash scripts/run-login-local.sh 를 실행하세요." >&2
    exit 1
fi

LABEL_KEY="com.spark.user.signup-local"
MYSQL_NAME="user-signup-mysql"
MYSQL_VOLUME="user-signup-mysql-data"
MYSQL_PORT="13306"
APP_PORT="18080"
GMAIL_SMTP_HOST="smtp.gmail.com"
GMAIL_SMTP_PORT="587"

local_runtime_init() {
    detect_runtime_os
    local source="${BASH_SOURCE[0]}"
    local dir
    while [[ -L "$source" ]]; do
        dir="$(cd -P "$(dirname "$source")" && pwd)"
        source="$(readlink "$source")"
        [[ "$source" != /* ]] && source="${dir}/${source}"
    done
    local script_dir
    script_dir="$(cd -P "$(dirname "$source")" && pwd)"
    ROOT="$(cd -P "${script_dir}/.." && pwd)"
    LOCAL_DIR="${ROOT}/scripts/.local"
    PASSWORD_FILE="${LOCAL_DIR}/mysql-password"
    LOG_FILE="${LOCAL_DIR}/boot.log"
    APP_PID=""
    TAIL_PID=""
    LOG_FILTER_PID=""
    LOG_FIFO=""
    STOPPING="0"
    PASS=""
    KEY_TEMP_FILES=()
    COLLECTED_PIDS=""
}

# Git Bash는 OSTYPE이 cygwin이고 uname은 MINGW다. macOS 기본 bash 3.2에서도 같은 분기를 쓴다.
detect_runtime_os() {
    local name="${OSTYPE:-unknown}"
    case "$name" in
        cygwin*|msys*)
            RUNTIME_OS="windows"
            return
            ;;
        darwin*)
            RUNTIME_OS="macos"
            return
            ;;
        linux*)
            RUNTIME_OS="linux"
            return
            ;;
    esac
    name="$(uname -s 2>/dev/null || printf '%s' unknown)"
    case "$name" in
        MINGW*|MSYS*|CYGWIN*)
            RUNTIME_OS="windows"
            ;;
        Darwin)
            RUNTIME_OS="macos"
            ;;
        Linux)
            RUNTIME_OS="linux"
            ;;
        *)
            RUNTIME_OS="unknown"
            ;;
    esac
}

die() {
    echo "$1" >&2
    exit 1
}

# 실패 상태를 if로 돌려준다. macOS 기본 bash 3.2는 함수 안의 실패를 if 밖에서도 스크립트 종료로 본다.
docker_cli() {
    if [[ "$RUNTIME_OS" == "windows" ]]; then
        if MSYS_NO_PATHCONV=1 command docker "$@"; then
            return 0
        fi
        return 1
    fi
    if command docker "$@"; then
        return 0
    fi
    return 1
}

# Windows Docker Desktop은 C:/ 경로가 필요하다. macOS와 Linux는 그 환경의 경로를 그대로 쓴다.
host_path_for_docker() {
    local path="$1"
    local converted=""
    if [[ "$RUNTIME_OS" == "windows" ]]; then
        if ! command -v cygpath >/dev/null 2>&1; then
            die "Windows에서는 Git Bash의 cygpath가 필요합니다. Git Bash에서 실행하세요."
        fi
        converted="$(cygpath -m "$path")" || die "Windows 경로로 바꾸지 못했습니다."
        printf '%s\n' "$converted"
        return 0
    fi
    printf '%s\n' "$path"
}

# macOS mktemp는 템플릿이 없으면 실패할 수 있다. Windows Git Bash의 mktemp 동작은 유지한다.
make_temp_file() {
    local file=""
    if [[ "$RUNTIME_OS" == "windows" ]]; then
        file="$(mktemp)" || die "임시 파일을 만들지 못했습니다."
    else
        file="$(mktemp "${TMPDIR:-/tmp}/spark-user-local.XXXXXX")" || die "임시 파일을 만들지 못했습니다."
    fi
    if [[ ! -f "$file" ]]; then
        die "임시 파일을 만들지 못했습니다."
    fi
    printf '%s\n' "$file"
}

list_child_pids() {
    local pid="$1"
    local lines=""
    if command -v pgrep >/dev/null 2>&1; then
        lines="$(pgrep -P "$pid" 2>/dev/null || true)"
    elif command -v ps >/dev/null 2>&1 && command -v awk >/dev/null 2>&1; then
        # ps -ef의 PID, PPID 열은 Linux, macOS, Git Bash에서 같다. GNU -eo와 BSD -ax는 빼 둔다.
        lines="$(ps -ef | awk -v parent="$pid" 'NR > 1 && $3 == parent { print $2 }' || true)"
    fi
    if [[ -n "$lines" ]]; then
        printf '%s\n' "$lines"
    fi
}

collect_descendants() {
    local pid="$1"
    local child=""
    local children=""
    if [[ ! "$pid" =~ ^[0-9]+$ ]]; then
        return 0
    fi
    case " ${COLLECTED_PIDS} " in
        *" ${pid} "*)
            return 0
            ;;
    esac
    COLLECTED_PIDS="${COLLECTED_PIDS} ${pid}"
    printf '%s\n' "$pid"
    children="$(list_child_pids "$pid")"
    for child in $children; do
        collect_descendants "$child"
    done
}

signal_pids() {
    local pids="$1"
    local sig="$2"
    local one=""
    for one in $pids; do
        if [[ "$one" == "$$" || "$one" == "0" || "$one" == "1" ]]; then
            continue
        fi
        if [[ "$one" =~ ^[0-9]+$ ]]; then
            kill "-${sig}" "$one" >/dev/null 2>&1 || true
        fi
    done
}

# Git Bash의 $! 는 Windows PID가 아니다. taskkill은 /proc/<pid>/winpid 가 필요하다.
windows_pid() {
    local pid="$1"
    local win=""
    if [[ -r "/proc/${pid}/winpid" ]]; then
        win="$(tr -d '\r\n' < "/proc/${pid}/winpid" 2>/dev/null || true)"
    fi
    if [[ ! "$win" =~ ^[0-9]+$ || "$win" == "0" ]]; then
        win="$(ps -l -p "$pid" 2>/dev/null | awk 'NR > 1 { print $4; exit }' || true)"
    fi
    if [[ "$win" =~ ^[0-9]+$ && "$win" != "0" ]]; then
        printf '%s\n' "$win"
        return 0
    fi
    return 1
}

# Gradle이 띄운 JVM까지 끝내야 회원 앱 포트가 빠진다. MySQL 컨테이너는 자식이 아니라 건드리지 않는다.
stop_app_process() {
    local pid="$1"
    local snapshot=""
    local one=""
    local win=""
    local i=0
    if [[ -z "$pid" || "$pid" == "$$" || "$pid" == "0" || "$pid" == "1" ]]; then
        return 0
    fi
    if [[ "$RUNTIME_OS" == "windows" ]]; then
        if ! command -v taskkill >/dev/null 2>&1; then
            echo "Windows에서는 앱 종료에 taskkill이 필요합니다. Git Bash에서 실행하세요." >&2
            return 0
        fi
        COLLECTED_PIDS=""
        snapshot="$(collect_descendants "$pid")"
        for one in $snapshot; do
            if [[ ! "$one" =~ ^[0-9]+$ || "$one" == "$$" ]]; then
                continue
            fi
            win="$(windows_pid "$one" || true)"
            if [[ "$win" =~ ^[0-9]+$ ]]; then
                taskkill //F //T //PID "$win" >/dev/null 2>&1 || true
            fi
        done
        wait "$pid" >/dev/null 2>&1 || true
        return 0
    fi
    COLLECTED_PIDS=""
    snapshot="$(collect_descendants "$pid")"
    signal_pids "$snapshot" TERM
    while [[ "$i" -lt 8 ]]; do
        if ! port_listening "$APP_PORT"; then
            break
        fi
        sleep 1
        i=$((i + 1))
    done
    if port_listening "$APP_PORT"; then
        signal_pids "$snapshot" KILL
        i=0
        while [[ "$i" -lt 5 ]]; do
            if ! port_listening "$APP_PORT"; then
                break
            fi
            sleep 1
            i=$((i + 1))
        done
    fi
    wait "$pid" >/dev/null 2>&1 || true
}

wipe_local_secrets() {
    local path
    PASS=""
    MAIL_PASSWORD=""
    JWT_PRIVATE_PEM=""
    JWT_PUBLIC_PEM=""
    if [[ "${#KEY_TEMP_FILES[@]}" -gt 0 ]]; then
        for path in "${KEY_TEMP_FILES[@]}"; do
            rm -f "$path"
        done
        KEY_TEMP_FILES=()
    fi
}

# BEGIN부터 대응 END까지는 기록하지 않는다. END가 없으면 그 구간은 버린다.
# 한 줄의 \n PEM도 같은 범위다. 정상 줄은 그대로 둔다.
redact_pem_stream() {
    local line kind="" marker rest end_marker out
    while IFS= read -r line || [[ -n "${line:-}" ]]; do
        line="${line//$'\r'/}"
        if [[ -n "$kind" ]]; then
            end_marker="-----END ${kind}-----"
            if [[ "$line" != *"$end_marker"* ]]; then
                continue
            fi
            line="${line#*"$end_marker"}"
            kind=""
        fi
        out=""
        while [[ "$line" =~ -----BEGIN[[:space:]]([A-Z ]*KEY)----- ]]; do
            marker="${BASH_REMATCH[0]}"
            kind="${BASH_REMATCH[1]}"
            out+="${line%%"$marker"*}"
            rest="${line#*"$marker"}"
            end_marker="-----END ${kind}-----"
            if [[ "$rest" == *"$end_marker"* ]]; then
                line="${rest#*"$end_marker"}"
                kind=""
                continue
            fi
            if [[ -n "$out" ]]; then
                printf '%s\n' "$out"
            fi
            line=""
            break
        done
        if [[ -z "$kind" ]]; then
            out+="$line"
            printf '%s\n' "$out"
        fi
    done
}

scrub_boot_log() {
    local tmp
    if [[ ! -f "${LOG_FILE:-}" ]]; then
        return
    fi
    if ! grep -q -E -e "-----BEGIN [A-Z ]*KEY-----" "$LOG_FILE"; then
        return
    fi
    tmp="$(make_temp_file)"
    redact_pem_stream < "$LOG_FILE" > "$tmp" || true
    cat "$tmp" > "$LOG_FILE"
    rm -f "$tmp"
}

# 앱 출력을 파일에 쓰기 전에 걸러 둔다. tail과 실패 출력은 그 파일만 본다.
log_command() {
    mkdir -p "$LOCAL_DIR"
    : > "$LOG_FILE"
    LOG_FIFO="${LOCAL_DIR}/boot.fifo"
    rm -f "$LOG_FIFO"
    mkfifo "$LOG_FIFO"
    redact_pem_stream < "$LOG_FIFO" >> "$LOG_FILE" &
    LOG_FILTER_PID=$!
    "$@" >"$LOG_FIFO" 2>&1 &
    APP_PID=$!
}

finish_failed_app_log() {
    local i
    if [[ -n "${APP_PID:-}" ]]; then
        wait "$APP_PID" >/dev/null 2>&1 || true
    fi
    # 자식이 파이프를 잡고 있으면 필터는 EOF를 받지 못한다. 키 구간은 아직 파일에 없다.
    if [[ -n "${LOG_FILTER_PID:-}" ]]; then
        for i in 1 2 3 4 5; do
            if ! kill -0 "$LOG_FILTER_PID" >/dev/null 2>&1; then
                break
            fi
            sleep 0.1
        done
        if kill -0 "$LOG_FILTER_PID" >/dev/null 2>&1; then
            kill "$LOG_FILTER_PID" >/dev/null 2>&1 || true
        fi
        wait "$LOG_FILTER_PID" >/dev/null 2>&1 || true
        LOG_FILTER_PID=""
    fi
    if [[ -n "${LOG_FIFO:-}" ]]; then
        rm -f "$LOG_FIFO"
        LOG_FIFO=""
    fi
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
        stop_app_process "$APP_PID"
    fi
    if [[ -n "${LOG_FILTER_PID:-}" ]]; then
        kill "$LOG_FILTER_PID" >/dev/null 2>&1 || true
        wait "$LOG_FILTER_PID" >/dev/null 2>&1 || true
        LOG_FILTER_PID=""
    fi
    if [[ -n "${LOG_FIFO:-}" ]]; then
        rm -f "$LOG_FIFO"
        LOG_FIFO=""
    fi
    if docker_cli container inspect "$MYSQL_NAME" >/dev/null 2>&1; then
        docker_cli exec "$MYSQL_NAME" rm -f /tmp/signup-client.cnf >/dev/null 2>&1 || true
    fi
    scrub_boot_log
    wipe_local_secrets
    exit "$code"
}

require_file() {
    local relative="$1"
    if [[ ! -f "${ROOT}/${relative}" ]]; then
        die "필요한 파일이 없습니다: ${relative}. ZIP은 저장소 루트가 보이게 풀어야 합니다."
    fi
}

port_check_hint() {
    local port="$1"
    case "$RUNTIME_OS" in
        windows)
            printf '%s\n' "netstat -ano | grep ':${port}'"
            ;;
        macos)
            printf '%s\n' "lsof -nP -iTCP:${port} -sTCP:LISTEN"
            ;;
        *)
            printf '%s\n' "ss -ltn | grep ':${port}'"
            ;;
    esac
}

port_listening() {
    local port="$1"
    case "$RUNTIME_OS" in
        windows)
            if netstat -ano | tr -d '\r' | grep -E "[:.]${port}[[:space:]].*(LISTENING|수신 대기)" >/dev/null 2>&1; then
                return 0
            fi
            ;;
        macos)
            if lsof -nP -iTCP:"${port}" -sTCP:LISTEN >/dev/null 2>&1; then
                return 0
            fi
            ;;
        linux)
            if command -v ss >/dev/null 2>&1; then
                if ss -ltn | grep -E ":${port}([^0-9]|$)" >/dev/null 2>&1; then
                    return 0
                fi
            elif lsof -nP -iTCP:"${port}" -sTCP:LISTEN >/dev/null 2>&1; then
                return 0
            fi
            ;;
    esac
    return 1
}

container_running() {
    local name="$1"
    local running
    running="$(docker_cli inspect -f '{{.State.Running}}' "$name" 2>/dev/null | tr -d '\r' || true)"
    if [[ "$running" == "true" ]]; then
        return 0
    fi
    return 1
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
    # 멈춰 있는 컨테이너는 docker port가 비어 있다. 설정된 바인딩으로 확인한다.
    published="$(docker_cli inspect -f "{{(index (index .HostConfig.PortBindings \"${container_port}/tcp\") 0).HostIp}}:{{(index (index .HostConfig.PortBindings \"${container_port}/tcp\") 0).HostPort}}" "$name" 2>/dev/null | tr -d '\r' || true)"
    if [[ "$published" != "$expected" ]]; then
        die "컨테이너 ${name} 의 포트가 ${expected} 가 아닙니다. 현재 설정은 ${published:-없음} 입니다. 컨테이너는 변경하지 않고 종료합니다."
    fi
}

require_port_free() {
    local port="$1"
    local purpose="$2"
    if port_listening "$port"; then
        echo "127.0.0.1:${port} (${purpose}) 이 이미 사용 중입니다." >&2
        echo "이 스크립트는 그 프로그램을 종료하지 않고, 컨테이너와 데이터도 지우지 않습니다." >&2
        echo "그 주소의 프로그램을 직접 끈 뒤 같은 명령을 다시 실행하세요. 이 검증용 앱이면 그 터미널에서 Ctrl+C 입니다." >&2
        echo "확인: $(port_check_hint "$port")" >&2
        exit 1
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
    local i=0
    echo "MySQL이 접속을 받을 때까지 기다립니다."
    while [[ "$i" -lt 60 ]]; do
        i=$((i + 1))
        if write_client_cnf >/dev/null 2>&1 && mysql_query "SELECT 1" >/dev/null 2>&1; then
            echo "MySQL 접속을 확인했습니다. 호스트 포트는 ${MYSQL_PORT} 입니다."
            return 0
        fi
        sleep 3
    done
    die "테스트 MySQL에 접속하지 못했습니다. 컨테이너와 볼륨은 그대로 두고 종료합니다. Docker를 확인한 뒤 같은 명령을 다시 실행하세요. Windows와 macOS는 Docker Desktop, Linux는 Docker 데몬입니다."
}

table_exists() {
    local schema="$1"
    local table="$2"
    local found
    found="$(trim "$(mysql_query "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='${schema}' AND table_name='${table}' AND table_type='BASE TABLE'")")"
    if [[ "$found" == "1" ]]; then
        return 0
    fi
    return 1
}

# BSD sed는 \+를 한 번 이상으로 보지 않는다. 약관 시드 비교용으로 공백만 한 칸으로 맞춘다.
collapse_spaces() {
    local line=""
    while IFS= read -r line || [[ -n "$line" ]]; do
        line="${line//$'\t'/ }"
        while [[ "$line" == *"  "* ]]; do
            line="${line//  / }"
        done
        printf '%s\n' "$line"
    done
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
        actual="$(mysql_query "SELECT terms_code, required_flag FROM member.terms_document ORDER BY terms_code, terms_uuid" | tr -d '\r' | collapse_spaces)"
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
    host_path="$(host_path_for_docker "$PASSWORD_FILE")"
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

read_gmail_account() {
    local username="${MAIL_USERNAME:-}"
    local password="${MAIL_PASSWORD:-}"
    username="$(trim "$username")"
    if [[ -z "$username" || -z "$password" ]]; then
        if [[ ! -t 0 ]]; then
            die "MAIL_USERNAME 또는 MAIL_PASSWORD 가 없습니다. 터미널에서 이 명령을 실행해 입력하세요."
        fi
    fi
    if [[ -z "$username" ]]; then
        read -r -p "발신 Gmail 주소: " username
        username="$(trim "$username")"
    fi
    if [[ ! "$username" =~ ^[^[:space:]@]+@[^[:space:]@]+\.[^[:space:]@]+$ ]]; then
        die "발신 Gmail 주소 형식이 아닙니다."
    fi
    if [[ -z "$password" ]]; then
        read -r -s -p "Gmail 앱 비밀번호: " password
        printf '\n'
    fi
    # 화면에 띄워진 공백은 앱 비밀번호가 아니다. 값은 이 프로세스 메모리에만 둔다.
    password="${password//[[:space:]]/}"
    if [[ -z "$password" ]]; then
        die "Gmail 앱 비밀번호가 없습니다."
    fi
    export MAIL_USERNAME="$username"
    export MAIL_PASSWORD="$password"
    export MAIL_FROM="$username"
    export MAIL_HOST="$GMAIL_SMTP_HOST"
    export MAIL_PORT="$GMAIL_SMTP_PORT"
    export MAIL_SMTP_STARTTLS="true"
    echo "Gmail SMTP ${GMAIL_SMTP_HOST}:${GMAIL_SMTP_PORT}, STARTTLS를 사용합니다. 앱 비밀번호는 출력하지 않습니다."
}

launch_local_app() {
    # 부모 환경의 배포용 DB 값이 있어도 이 프로세스만 로컬 테스트 DB를 본다. 값은 출력하지 않는다.
    export DB_URL="jdbc:mysql://127.0.0.1:${MYSQL_PORT}/member"
    export DB_USERNAME="root"
    export DB_PASSWORD="$PASS"
    export SPRING_DATASOURCE_URL="$DB_URL"
    export SPRING_DATASOURCE_USERNAME="$DB_USERNAME"
    export SPRING_DATASOURCE_PASSWORD="$PASS"
    export SERVER_PORT="$APP_PORT"
    export SPRING_PROFILES_ACTIVE="local"
    log_command bash "$ROOT/gradlew" --no-daemon --console=plain bootRun --args="--spring.profiles.active=local"
}

print_ready() {
    cat <<EOF

회원 앱이 준비되었습니다.
백엔드 기본 URL: http://127.0.0.1:${APP_PORT}
Swagger URL: http://127.0.0.1:${APP_PORT}/swagger-ui.html

Swagger 요청 순서는 1. 인증번호 발송, 2. 인증번호 확인, 3. 최종 가입 입니다. 자세한 순서는 docs/email-signup-api-examples.md 와 같습니다.
인증번호는 발송 요청에 입력한 주소의 실제 이메일함에서 확인합니다. 2번 예시의 번호와 3번 예시의 증표만 그 값으로 바꿉니다.
앱 준비 확인은 GET /api/v1/terms 가 200이고 약관 4건인지입니다. 약관 데이터가 다르면 그 응답의 필수 ID를 3번 예시에 넣습니다.
프론트를 함께 띄우면 그 프론트의 API 주소 또는 개발 프록시를 위의 백엔드 기본 URL에 맞춥니다. 방법은 README의 실행 방법에 있습니다.
종료는 Ctrl+C 입니다. 앱만 멈추고 MySQL과 회원 데이터는 유지됩니다.
EOF
}

start_local_app() {
    local i=0
    local ready="0"
    require_port_free "$APP_PORT" "회원 앱"
    mkdir -p "$LOCAL_DIR"
    : > "$LOG_FILE"
    cd "$ROOT"
    echo "회원 앱을 local 프로필로 시작합니다. 로그: scripts/.local/boot.log"
    launch_local_app
    while [[ "$i" -lt 120 ]]; do
        i=$((i + 1))
        if ! kill -0 "$APP_PID" >/dev/null 2>&1; then
            echo "회원 앱이 준비되기 전에 종료되었습니다. 마지막 로그:" >&2
            finish_failed_app_log
            scrub_boot_log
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
        scrub_boot_log
        tail -n 40 "$LOG_FILE" >&2 || true
        exit 1
    fi
    print_ready
    tail -n 0 -f "$LOG_FILE" &
    TAIL_PID="$!"
    wait "$APP_PID"
}

require_local_tools() {
    local java_line java_major
    case "$RUNTIME_OS" in
        windows)
            if ! command -v cygpath >/dev/null 2>&1; then
                die "Windows에서는 Git Bash의 cygpath가 필요합니다. Git Bash에서 실행하세요."
            fi
            if ! command -v netstat >/dev/null 2>&1; then
                die "netstat이 없습니다. Git Bash에서 실행하세요."
            fi
            if ! command -v taskkill >/dev/null 2>&1; then
                die "taskkill이 없습니다. Git Bash에서 실행하세요."
            fi
            ;;
        macos)
            if ! command -v lsof >/dev/null 2>&1; then
                die "lsof가 없습니다. macOS 기본 명령이 PATH에 있는지 확인하세요."
            fi
            if ! command -v pgrep >/dev/null 2>&1 && ! command -v ps >/dev/null 2>&1; then
                die "프로세스 종료에 pgrep 또는 ps가 필요합니다."
            fi
            ;;
        linux)
            if ! command -v ss >/dev/null 2>&1 && ! command -v lsof >/dev/null 2>&1; then
                die "포트 확인에 ss 또는 lsof가 필요합니다. 예: sudo apt install iproute2"
            fi
            if ! command -v pgrep >/dev/null 2>&1 && ! command -v ps >/dev/null 2>&1; then
                die "프로세스 종료에 pgrep 또는 ps가 필요합니다."
            fi
            ;;
        *)
            die "Windows Git Bash, macOS 터미널, Linux bash에서 실행하세요."
            ;;
    esac
    if ! command -v docker >/dev/null 2>&1; then
        if [[ "$RUNTIME_OS" == "linux" ]]; then
            die "Docker가 없습니다. Docker 엔진을 설치한 뒤 다시 실행하세요."
        fi
        die "Docker가 없습니다. Docker Desktop을 설치한 뒤 다시 실행하세요."
    fi
    if ! docker_cli info >/dev/null 2>&1; then
        if [[ "$RUNTIME_OS" == "linux" ]]; then
            die "Docker 데몬이 꺼져 있거나 아직 준비되지 않았습니다. Docker를 켠 뒤 다시 실행하세요."
        fi
        die "Docker Desktop이 꺼져 있거나 아직 준비되지 않았습니다. Docker Desktop을 켠 뒤 다시 실행하세요."
    fi
    if ! command -v java >/dev/null 2>&1; then
        die "Java가 없습니다. Temurin 17 이상을 설치하고 PATH에 넣은 뒤 다시 실행하세요."
    fi
    java_line="$(java -version 2>&1 | tr -d '\r' | head -n 1)"
    if [[ "$java_line" =~ \"([0-9]+) ]]; then
        java_major="${BASH_REMATCH[1]}"
        if (( java_major < 17 )); then
            die "Java 17 이상이 필요합니다. 현재: ${java_line}. Temurin 17 이상을 설치한 뒤 다시 실행하세요."
        fi
    else
        die "Java 버전을 확인하지 못했습니다. Java 17 이상을 설치하고 PATH에 넣은 뒤 다시 실행하세요."
    fi
    if ! command -v curl >/dev/null 2>&1; then
        case "$RUNTIME_OS" in
            windows)
                die "curl이 없습니다. Git Bash에 포함된 curl을 PATH에서 사용할 수 있게 한 뒤 다시 실행하세요."
                ;;
            macos)
                die "curl이 없습니다. macOS 기본 curl이 PATH에 있는지 확인하세요."
                ;;
            *)
                die "curl이 없습니다. curl 패키지를 설치한 뒤 다시 실행하세요."
                ;;
        esac
    fi
    require_file "gradlew"
    require_file "gradle/wrapper/gradle-wrapper.jar"
    require_file "gradle/wrapper/gradle-wrapper.properties"
}

require_sql_files() {
    require_file "docs/sql/member-schema.sql"
    require_file "docs/sql/email-verification-limit.sql"
}
