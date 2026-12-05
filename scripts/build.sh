#!/usr/bin/env bash
# runtime·converter·harness·console 컴파일 → build/<모듈>
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
rm -rf build/runtime build/converter build/harness build/console
mkdir -p build/runtime build/converter
javac -encoding UTF-8 -Xlint:all,-serial -d build/runtime $(find runtime/src/main/java -name '*.java')
javac -encoding UTF-8 -Xlint:all,-serial -d build/converter $(find converter/src/main/java -name '*.java')
mkdir -p build/harness
javac -encoding UTF-8 -Xlint:all,-serial -d build/harness $(find harness/src/main/java -name '*.java')
mkdir -p build/console
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) S=";" ;; *) S=":" ;; esac
javac -encoding UTF-8 -Xlint:all,-serial -cp "build/converter${S}build/harness" -d build/console $(find console/src/main/java -name '*.java')
echo "build ok"
