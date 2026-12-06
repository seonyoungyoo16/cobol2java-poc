#!/usr/bin/env bash
# 업무 포털 로그인 (samples/signon): 인증 서비스 AUTHSVC(COBOL)를 변환기로 Java 로 바꾸고,
# 그 Java 를 부르는 웹 서버를 빌드한 뒤 실행한다. 업무 규칙은 변환된 AUTHSVC 에만 있다.
#
# 사용법: scripts/signon.sh build             변환·컴파일만 (build/signon)
#         scripts/signon.sh [--seed] [--port N] 빌드 후 실행 (--seed: 초기 사용자로 데이터 폴더 out/signon 을 새로 만든다)
#   OPTIONS 환경변수: 컴파일 옵션 프로필 (docs/spec/compile-options.md)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) S=";" ;; *) S=":" ;; esac
[ -d build/runtime ] && [ -d build/converter ] || ./scripts/build.sh >/dev/null
rm -rf build/signon && mkdir -p build/signon/gen build/signon/classes
OPTS=()
[ -n "${OPTIONS:-}" ] && OPTS=(--options "$OPTIONS")
java -cp build/converter c2j.conv.Main convert --src samples/signon/cbl/AUTHSVC.cbl --copy samples/signon/cpy \
  --out build/signon/gen --package signon.cobol "${OPTS[@]}"
javac -encoding UTF-8 -cp build/runtime -d build/signon/classes build/signon/gen/signon/cobol/*.java \
  $(find samples/signon/server/src/main/java -name '*.java')
if [ "${1:-}" = build ]; then
  echo "signon build ok -> build/signon/classes"
  exit 0
fi
exec java -cp "build/runtime${S}build/signon/classes" signon.web.SignOnServer --root . --data out/signon "$@"
