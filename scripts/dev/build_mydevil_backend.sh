#!/bin/sh
# BUILD only: compile the pinned upstream candidate, never start it or deploy.
set -eu
umask 077
SOURCE_SHA=f07dbc74c353e87a7781203d8af74918aa6784c8
SOURCE_URL=https://github.com/android-sms-gateway/server.git

for tool in git go file shasum; do
    command -v "$tool" >/dev/null 2>&1 || {
        printf 'BLOCKED: missing %s\n' "$tool" >&2
        exit 1
    }
done
unset GOOS GOARCH CGO_ENABLED GOFLAGS
export GOTOOLCHAIN=local GOENV=off GOWORK=off
export GOPROXY=https://proxy.golang.org GOSUMDB=sum.golang.org
export GOPRIVATE='' GONOPROXY='' GONOSUMDB='' GOINSECURE=''
version=$(go env GOVERSION)
if ! printf '%s\n' "$version" | awk -F '[.]' '
    /^go[0-9]+[.][0-9]+([.]|$)/ {
        major=$1; sub(/^go/, "", major)
        if (major>1 || (major==1 && $2>=26)) ok=1
    }
    END {exit !ok}'; then
    echo "BLOCKED: Go 1.26+ required; found $version" >&2
    exit 1
fi

work=$(mktemp -d)
# Go creates read-only module directories. Remove only this build's cache.
cleanup() {
    rc=$?
    trap - EXIT
    if (
        cd "$work" &&
        if [ -d "$work/modcache" ]; then
            GOMODCACHE="$work/modcache" GOCACHE="$work/buildcache" go clean -modcache
        fi
    ) && rm -rf "$work"; then
        echo 'CLEANUP=PASS'
    else
        printf 'CLEANUP=FAIL; retained=%s\n' "$work" >&2
        if [ "$rc" -eq 0 ]; then rc=1; fi
    fi
    exit "$rc"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM
out=$(mktemp -d "$HOME/smsgate-backend-qa.XXXXXX")
echo "EVIDENCE_DIR=$out"

export GOMODCACHE="$work/modcache"
export GOCACHE="$work/buildcache"
export GOBIN="$work/bin"
export PATH="$GOBIN:$PATH"

git init -q "$work/source"
cd "$work/source"
git fetch --depth=1 "$SOURCE_URL" "$SOURCE_SHA"
git checkout -q --detach FETCH_HEAD
test "$(git rev-parse HEAD)" = "$SOURCE_SHA"
test -z "$(git status --porcelain)"
printf '%s\n' "$SOURCE_SHA" > "$out/source-sha.txt"
go version > "$out/go-version.txt"

# The reviewed upstream generator is a pinned Swagger CLI.
go mod download
go mod verify
go install github.com/swaggo/swag/cmd/swag@v1.16.6
go generate ./internal/sms-gateway/openapi
git diff --exit-code -- go.mod go.sum
go mod verify

CGO_ENABLED=0 GOOS=freebsd GOARCH=amd64 \
    go build -mod=readonly -trimpath \
    -ldflags="-X github.com/android-sms-gateway/server/internal/version.AppVersion=0.0.0-dev -X github.com/android-sms-gateway/server/internal/version.AppRelease=0" \
    -o "$out/sms-gateway" ./cmd/sms-gateway

go version -m "$out/sms-gateway" > "$out/build-info.txt"
grep -Eq 'GOOS=freebsd([[:space:]]|$)' "$out/build-info.txt"
grep -Eq 'GOARCH=amd64([[:space:]]|$)' "$out/build-info.txt"
grep -Eq 'CGO_ENABLED=0([[:space:]]|$)' "$out/build-info.txt"
file "$out/sms-gateway" > "$out/file-info.txt"
cp LICENSE "$out/LICENSE"
if [ -f NOTICE ]; then cp NOTICE "$out/NOTICE"; fi
(cd "$out" && shasum -a 256 sms-gateway > SHA256SUMS)
cat "$out/file-info.txt" "$out/SHA256SUMS"
printf '%s\n' "SOURCE_SHA=$SOURCE_SHA" "BACKEND_BUILD=PASS" \
    'BACKEND_TESTS=NOT_RUN' 'DEPENDENCY_SECURITY=NOT_EVALUATED' \
    'FREEBSD_RUNTIME=NOT_RUN' 'DATABASE=NOT_TOUCHED' 'DEPLOYMENT=NOT_STARTED'
