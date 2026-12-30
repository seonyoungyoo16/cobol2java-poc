#!/usr/bin/env bash
# AI 서버 연결 시험: scripts/ai-check.sh --url http://127.0.0.1:11434 [--gov out/governance] [--model 모델ID]
# 설정(형식·키·인증서·모델)은 <설정폴더>/ai-server.properties 에서 읽는다. 짧은 확인 문장만 보내고 소스는 보내지 않는다.
# 종료 코드: 0 연결됨, 1 실패, 2 설정·입력 오류. 설명: docs/ai-server.md
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
[ -d build/console ] || ./scripts/build.sh
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) S=";" ;; *) S=":" ;; esac
exec java -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8 -cp "build/converter${S}build/harness${S}build/console" c2j.console.AiCheck "$@"
