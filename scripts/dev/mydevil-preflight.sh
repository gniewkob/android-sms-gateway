#!/bin/sh
# Read-only host capability inventory. No deployment, network calls or secrets.
set -eu

printf '%s\n' '=== SMS GATEWAY MYDEVIL PREFLIGHT (READ ONLY) ==='
printf 'OS=%s\n' "$(uname -s)"
printf 'ARCH=%s\n' "$(uname -m)"
printf 'OS_RELEASE=%s\n' "$(uname -r)"
for tool in devil git go mysql mariadb curl openssl python3 node node22; do
    if command -v "$tool" >/dev/null 2>&1; then
        printf 'TOOL_%s=AVAILABLE\n' "$tool"
    else
        printf 'TOOL_%s=MISSING\n' "$tool"
    fi
done
if command -v go >/dev/null 2>&1; then
    # Do not let Go automatically download a newer toolchain.
    version=$(GOTOOLCHAIN=local go version 2>/dev/null || true)
    printf 'GO_VERSION=%s\n' "$(printf '%s' "$version" | awk '{print $3}')"
fi
printf 'OPEN_FILES_SOFT_LIMIT=%s\n' "$(ulimit -n)"
printf '%s\n' \
    'BINEXEC_POLICY=MANUAL_CHECK' \
    'PORT_RESERVATION=MANUAL_CHECK' \
    'DATABASE_SERVER_VERSION=NOT_QUERIED' \
    'LONG_RUNNING_PROCESS=NOT_TESTED' \
    'SSE_PROXY=NOT_TESTED' \
    'DEPLOYMENT=NOT_STARTED' \
    'PREFLIGHT=INVENTORY_ONLY'
