#!/usr/bin/env bash
# runtime·converter·harness·console 컴파일 → build/<모듈>
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
rm -rf build/runtime build/converter build/harness build/console
mkdir -p build/runtime build/converter
# 런타임은 JDK 8 에서도 돌아야 한다 (docs/architecture/jdk-version.md): Java 8 문법·API 로만 컴파일한다
javac -encoding UTF-8 --release 8 -Xlint:all,-serial,-options -d build/runtime $(find runtime/src/main/java -name '*.java')
javac -encoding UTF-8 -Xlint:all,-serial -d build/converter $(find converter/src/main/java -name '*.java')
mkdir -p build/harness
javac -encoding UTF-8 -Xlint:all,-serial -d build/harness $(find harness/src/main/java -name '*.java')
mkdir -p build/console
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) S=";" ;; *) S=":" ;; esac
javac -encoding UTF-8 -Xlint:all,-serial -cp "build/converter${S}build/harness" -d build/console $(find console/src/main/java -name '*.java')
# 업무 포털 로그인 서버 (samples/signon). 변환된 AUTHSVC 는 scripts/signon.sh 가 따로 만든다 (이름으로 불러 쓴다)
rm -rf build/signon-server && mkdir -p build/signon-server
javac -encoding UTF-8 -Xlint:all,-serial -cp build/runtime -d build/signon-server $(find samples/signon/server/src/main/java -name '*.java')
echo "build ok"
