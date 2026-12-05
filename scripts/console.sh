#!/usr/bin/env bash
# 전환 콘솔 실행: http://127.0.0.1:8790/  (다른 포트: PORT=9000 scripts/console.sh)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
[ -d build/console ] || ./scripts/build.sh
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) S=";" ;; *) S=":" ;; esac
exec java -cp "build/converter${S}build/harness${S}build/console" c2j.console.Server --port "${PORT:-8790}" "$@"
