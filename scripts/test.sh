#!/usr/bin/env bash
# 단위·통합 테스트 (JUnit 5). Docker 없이 실행된다. 원본 COBOL과의 실제 실행 비교는 scripts/equivalence.sh.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
JUNIT=vendor/junit-platform-console-standalone-1.11.4.jar
./scripts/build.sh >/dev/null
rm -rf build/test && mkdir -p build/test
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) S=";" ;; *) S=":" ;; esac
CP="build/runtime${S}build/converter${S}build/harness${S}build/console${S}build/signon-server"
javac -encoding UTF-8 -cp "$CP${S}$JUNIT" -d build/test $(find tests/src/test/java -name '*.java')
java -jar "$JUNIT" execute --class-path "$CP${S}build/test" --scan-class-path --disable-banner --details=tree "$@"
