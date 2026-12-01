#!/usr/bin/env bash
# 로컬 가입 확인 전용이다. Dockerfile, GitHub Actions, 기본 프로필, Dev·Prod 설정에는 연결하지 않는다.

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

local_runtime_init
trap on_exit EXIT INT TERM
require_local_tools
require_sql_files
start_mysql
wait_for_mysql
apply_schema_if_needed
read_gmail_account
start_local_app
