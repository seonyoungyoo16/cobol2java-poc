#!/usr/bin/env bash
# 같은 PC 의 AI 게이트웨이 실행: http://127.0.0.1:8791/anthropic  (다른 포트: PORT=9001 scripts/ai-gateway.sh)
# API 키는 ANTHROPIC_API_KEY 환경변수에서 게이트웨이만 읽는다. 요청 기록은 out/ai-gateway/requests-YYYYMM.jsonl.
# 콘솔 정책에 이 주소를 쓰려면 out/governance/governance.properties 의 ai.hosts 에 127.0.0.1 을 넣고 콘솔을 다시 시작한다.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
[ -d build/console ] || ./scripts/build.sh
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) S=";" ;; *) S=":" ;; esac
exec java -cp "build/converter${S}build/harness${S}build/console" c2j.console.AiGateway --port "${PORT:-8791}" "$@"
