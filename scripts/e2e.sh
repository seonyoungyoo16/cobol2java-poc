#!/usr/bin/env bash
# 화면 동작 테스트(Playwright). 콘솔 서버를 빈 통제 폴더·시드 계정으로 따로 띄워 실행한다.
#   PW_PATH: playwright-core 폴더, CHROME: Chromium 실행 파일 (없으면 설치된 playwright-core 기본값)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
PORT="${E2E_PORT:-18795}"
./scripts/build.sh >/dev/null
if curl -s -o /dev/null --max-time 2 "http://127.0.0.1:$PORT/"; then echo "포트 $PORT 를 이미 다른 프로그램이 쓰고 있습니다. E2E_PORT=다른번호 로 실행하세요." >&2; exit 2; fi
GOV="$(mktemp -d)"
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) S=";" ;; *) S=":" ;; esac
java -cp "build/converter${S}build/harness${S}build/console" c2j.console.Server --port "$PORT" --root "$ROOT" --gov "$GOV" --seed-accounts > "$GOV/server.log" 2>&1 &
PID=$!
trap 'kill $PID 2>/dev/null || true; rm -rf "$GOV"' EXIT
for _ in $(seq 1 60); do curl -s -o /dev/null "http://127.0.0.1:$PORT/" && break; kill -0 $PID 2>/dev/null || { cat "$GOV/server.log" >&2; exit 2; }; sleep 0.5; done
status=0
# [변환만] 콘솔은 COBOL→Java 변환 화면(인벤토리·코드 비교)만 연다. 숨긴 화면의 테스트는 건너뛴다.
#   되살릴 때: 아래 HIDDEN 에서 빼고 console/web 의 [변환만] 주석을 푼다.
HIDDEN="graph javamap nist runs-verdict"
for t in tests/e2e/*.e2e.cjs; do
  name="$(basename "$t" .e2e.cjs)"
  case " $HIDDEN " in *" $name "*) echo "건너뜀(숨긴 화면): $name"; continue ;; esac
  C2J_BASE="http://127.0.0.1:$PORT" node "$t" || status=1
done
exit $status
