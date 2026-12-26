#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
if [ -z "${MEALIE_TEST_URL:-}" ]; then
  echo "Without MEALIE_TEST_URL, MEALIE_TEST_USER and MEALIE_TEST_PASSWORD the tests against a real Mealie are skipped." >&2
fi
./gradlew spotlessCheck :app:lintDebug :app:testDebugUnitTest :app:assembleDebug "$@"
