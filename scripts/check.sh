#!/usr/bin/env bash
# Runs every check from CLAUDE_TASK.md: Go build + tests, shared KMP tests, Android debug build, iOS compile.
# Go handler tests use TEST_DATABASE_URL (default: local weclean_test database; created if missing).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
export PATH="/opt/homebrew/opt/postgresql@16/bin:$PATH"
export TEST_DATABASE_URL="${TEST_DATABASE_URL:-postgres://localhost:5432/weclean_test?sslmode=disable}"
if command -v createdb >/dev/null && [[ "$TEST_DATABASE_URL" == *localhost*weclean_test* ]]; then
  createdb weclean_test 2>/dev/null || true
fi

echo "== Go server =="
(cd "$ROOT/server" && go vet ./... && go build ./... && go test -count=1 ./...)

if [[ "${1:-}" == "--go-only" ]]; then exit 0; fi

echo "== Kotlin Multiplatform =="
(cd "$ROOT/applications/facilitymanagement" && ./gradlew --console=plain \
  :sharedLogic:allTests :sharedUI:allTests :androidApp:assembleDebug :sharedUI:compileKotlinIosSimulatorArm64)
echo "All checks passed."
