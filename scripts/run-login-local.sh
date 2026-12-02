#!/usr/bin/env bash
# 로컬 로그인 확인 전용이다. Dockerfile, GitHub Actions, 기본 프로필, Dev·Prod 설정에는 연결하지 않는다.
# 테스트 MySQL 준비와 Gmail 입력은 scripts/local-runtime-common.sh 를 그대로 쓴다.

set -eu
set +x

if [[ "${BASH_SOURCE[0]}" != "$0" ]]; then
    echo "이 스크립트는 source 하지 말고 bash로 실행하세요." >&2
    return 1
fi

SOURCE="${BASH_SOURCE[0]}"
while [[ -L "$SOURCE" ]]; do
    DIR="$(cd -P "$(dirname "$SOURCE")" && pwd)"
    SOURCE="$(readlink "$SOURCE")"
    [[ "$SOURCE" != /* ]] && SOURCE="${DIR}/${SOURCE}"
done
SCRIPT_DIR="$(cd -P "$(dirname "$SOURCE")" && pwd)"
if [[ ! -f "${SCRIPT_DIR}/local-runtime-common.sh" ]]; then
    echo "필요한 파일이 없습니다: scripts/local-runtime-common.sh. ZIP은 저장소 루트가 보이게 풀어야 합니다." >&2
    exit 1
fi
# shellcheck disable=SC1091
source "${SCRIPT_DIR}/local-runtime-common.sh"

LOGIN_ONLY="0"

print_openssl_install_help() {
    echo "OpenSSL이 없거나 RSA 키를 만드는 genpkey를 사용할 수 없습니다. 앱과 MySQL은 시작하지 않습니다." >&2
    echo "확인: openssl version" >&2
    case "${RUNTIME_OS:-unknown}" in
        windows)
            cat <<'EOF' >&2
Git for Windows를 다시 설치하면 Git Bash의 openssl이 포함되는 경우가 많습니다. 설치 뒤 Git Bash를 다시 여세요.
없으면 Win64 OpenSSL Light를 설치한 뒤 Git Bash를 다시 여세요.
  https://slproweb.com/products/Win32OpenSSL.html
EOF
            ;;
        macos)
            cat <<'EOF' >&2
macOS에 openssl 명령이 없으면 Xcode Command Line Tools를 설치하세요.
  xcode-select --install
기본 LibreSSL에 genpkey가 없으면 Homebrew OpenSSL 3을 PATH에 넣으세요.
  brew install openssl@3
EOF
            ;;
        linux)
            echo "Linux에서는 openssl 패키지를 설치한 뒤 다시 실행하세요. 예: sudo apt install openssl" >&2
            ;;
        *)
            echo "Windows Git Bash, macOS 터미널, Linux bash에서 openssl genpkey를 사용할 수 있어야 합니다." >&2
            ;;
    esac
}

require_openssl() {
    if ! command -v openssl >/dev/null 2>&1; then
        print_openssl_install_help
        exit 1
    fi
}

pem_for_env() {
    local pem="$1"
    pem="${pem//$'\r'/}"
    printf '%s' "${pem//$'\n'/\\n}"
}

generate_login_keys() {
    local err private_encoded public_encoded
    umask 077
    err="$(make_temp_file)"
    KEY_TEMP_FILES+=("$err")
    if ! JWT_PRIVATE_PEM="$(openssl genpkey -algorithm RSA -pkeyopt rsa_keygen_bits:2048 2>"$err")"; then
        echo "테스트용 RSA 개인키를 만들지 못했습니다. 앱은 시작하지 않습니다." >&2
        if ! grep -q "BEGIN " "$err"; then
            cat "$err" >&2
        fi
        print_openssl_install_help
        exit 1
    fi
    if [[ "$JWT_PRIVATE_PEM" != *"BEGIN PRIVATE KEY"* || "$JWT_PRIVATE_PEM" == *"BEGIN RSA PRIVATE KEY"* ]]; then
        echo "개인키는 PKCS#8 PEM(BEGIN PRIVATE KEY)이어야 합니다. 앱은 시작하지 않습니다." >&2
        exit 1
    fi
    set -o pipefail
    if ! JWT_PUBLIC_PEM="$(printf '%s\n' "$JWT_PRIVATE_PEM" | openssl pkey -pubout 2>"$err")"; then
        set +o pipefail
        echo "테스트용 RSA 공개키를 만들지 못했습니다. 앱은 시작하지 않습니다." >&2
        if ! grep -q "BEGIN " "$err"; then
            cat "$err" >&2
        fi
        exit 1
    fi
    set +o pipefail
    if [[ "$JWT_PUBLIC_PEM" != *"BEGIN PUBLIC KEY"* ]]; then
        echo "공개키는 X.509 PEM(BEGIN PUBLIC KEY)이어야 합니다. 앱은 시작하지 않습니다." >&2
        exit 1
    fi
    private_encoded="$(pem_for_env "$JWT_PRIVATE_PEM")"
    public_encoded="$(pem_for_env "$JWT_PUBLIC_PEM")"
    if [[ "$private_encoded" != *"BEGIN PRIVATE KEY"* || "$private_encoded" != *'\n'* ]]; then
        echo "개인키를 환경변수 형식으로 만들지 못했습니다. 앱은 시작하지 않습니다." >&2
        exit 1
    fi
    if [[ "$public_encoded" != *"BEGIN PUBLIC KEY"* || "$public_encoded" != *'\n'* ]]; then
        echo "공개키를 환경변수 형식으로 만들지 못했습니다. 앱은 시작하지 않습니다." >&2
        exit 1
    fi
    rm -f "$err"
    KEY_TEMP_FILES=()
    echo "이 실행용 RS256 키를 만들었습니다. 키는 출력하거나 파일로 남기지 않습니다. 재시작하면 이전 로컬 토큰은 쓸 수 없습니다."
}

# MSYS 경로 변환은 Windows에서 env가 JVM을 띄울 때만 끈다. 키는 이 자식 프로세스에만 넘긴다.
exec_logged_app() {
    if [[ "${RUNTIME_OS:-}" == "windows" ]]; then
        exec env MSYS_NO_PATHCONV=1 MSYS2_ARG_CONV_EXCL='*' "$@"
    fi
    exec env "$@"
}

launch_local_app() {
    local private_key public_key
    local mail_host="" mail_port="" mail_username="" mail_password="" mail_from="" mail_starttls=""
    private_key="$(pem_for_env "$JWT_PRIVATE_PEM")"
    public_key="$(pem_for_env "$JWT_PUBLIC_PEM")"
    if [[ "$LOGIN_ONLY" != "1" ]]; then
        mail_host="${MAIL_HOST:-}"
        mail_port="${MAIL_PORT:-}"
        mail_username="${MAIL_USERNAME:-}"
        mail_password="${MAIL_PASSWORD:-}"
        mail_from="${MAIL_FROM:-}"
        mail_starttls="${MAIL_SMTP_STARTTLS:-}"
    fi
    # 발급자, 대상, TTL, 키는 이 자식 프로세스에만 넘긴다. 화면과 로그에는 남기지 않는다.
    log_command exec_logged_app \
        DB_URL="jdbc:mysql://127.0.0.1:${MYSQL_PORT}/member" \
        DB_USERNAME="root" \
        DB_PASSWORD="$PASS" \
        SPRING_DATASOURCE_URL="jdbc:mysql://127.0.0.1:${MYSQL_PORT}/member" \
        SPRING_DATASOURCE_USERNAME="root" \
        SPRING_DATASOURCE_PASSWORD="$PASS" \
        SERVER_PORT="$APP_PORT" \
        SERVER_ADDRESS="127.0.0.1" \
        SPRING_PROFILES_ACTIVE="local" \
        MAIL_HOST="$mail_host" \
        MAIL_PORT="$mail_port" \
        MAIL_USERNAME="$mail_username" \
        MAIL_PASSWORD="$mail_password" \
        MAIL_FROM="$mail_from" \
        MAIL_SMTP_STARTTLS="$mail_starttls" \
        JWT_PRIVATE_KEY="$private_key" \
        JWT_PUBLIC_KEY="$public_key" \
        JWT_ISSUER="http://127.0.0.1:${APP_PORT}" \
        JWT_AUDIENCE="respark-local" \
        JWT_ACCESS_TOKEN_TTL="PT30M" \
        bash "$ROOT/gradlew" --no-daemon --console=plain bootRun \
            --args="--spring.profiles.active=local --server.address=127.0.0.1"
    private_key=""
    public_key=""
    mail_password=""
    JWT_PRIVATE_PEM=""
    JWT_PUBLIC_PEM=""
}

print_ready() {
    cat <<EOF

회원 앱이 준비되었습니다.
백엔드 기본 URL: http://127.0.0.1:${APP_PORT}
Swagger URL: http://127.0.0.1:${APP_PORT}/swagger-ui.html

이 실행에서만 쓰는 RS256 키입니다. 재시작하면 이전 로컬 토큰은 다시 쓸 수 없습니다. 로그인부터 다시 하세요.
가입 201은 계정 생성입니다. 로그인 토큰은 POST /api/v1/auth/login 200의 Authorization 헤더입니다.
Swagger Authorize에는 Bearer를 뺀 토큰 문자열만 넣습니다. curl과 프론트는 Authorization에 Bearer를 한 번 붙입니다.
절차는 docs/email-login-access.md 입니다.
EOF
    if [[ "$LOGIN_ONLY" == "1" ]]; then
        echo "메일 설정 없이 로그인만 확인합니다. 이미 가입한 계정으로 POST /api/v1/auth/login 을 실행하세요."
    else
        echo "Gmail SMTP로 가입 메일을 보낼 수 있습니다. 가입 순서는 docs/email-signup-api-examples.md 입니다."
    fi
    cat <<EOF
종료는 Ctrl+C 입니다. 앱만 멈추고 MySQL과 회원 데이터는 유지됩니다.
EOF
}

if [[ "$#" -gt 1 ]]; then
    die "옵션은 --login-only 만 받습니다. 예: bash scripts/run-login-local.sh --login-only"
fi
if [[ "$#" -eq 1 && "$1" != "--login-only" ]]; then
    die "알 수 없는 옵션입니다. 이미 가입한 계정만 확인할 때는 bash scripts/run-login-local.sh --login-only"
fi
if [[ "$#" -eq 1 ]]; then
    LOGIN_ONLY="1"
fi

local_runtime_init
trap on_exit EXIT INT TERM
require_local_tools
require_sql_files
require_openssl
generate_login_keys
start_mysql
wait_for_mysql
apply_schema_if_needed
if [[ "$LOGIN_ONLY" == "1" ]]; then
    echo "기존 로컬 계정으로 로그인만 확인합니다. Gmail SMTP는 묻지 않고 앱에도 넘기지 않습니다."
else
    read_gmail_account
fi
start_local_app
