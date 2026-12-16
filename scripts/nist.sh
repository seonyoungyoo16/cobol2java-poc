#!/usr/bin/env bash
# NIST COBOL85 회귀 지표: 공인 검증 묶음(CCVS85 newcob.val)의 프로그램을 원본(GnuCOBOL)과 변환 Java 로 실행해 모듈별로 집계한다.
# 결과: out/nist/nist.json (콘솔 "NIST 회귀" 화면). 프로그램별 산출물은 out/nist/{cobol,java}/<모듈>/<프로그램>/.
#
# 사용법: scripts/nist.sh [모듈...]      예) scripts/nist.sh NC SQ IX   (생략하면 전체 모듈)
# 준비: vendor/nist/newcob.val.tar.gz (GnuCOBOL 프로젝트 배포본, 3,368,733바이트). 저장소에는 넣지 않는다(.gitignore).
#   받는 곳: https://sourceforge.net/projects/gnucobol/files/nist/newcob.val.tar.gz
#   은행 안에서는 반입 절차로 들여온 같은 파일을 쓴다. 아래 SHA-256 이 다르면 멈춘다.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
SHA=e4513f26a9b38911f7bf882fe3d3339a80b45cabc2caf85eb3055b0f5ce87ee0
TGZ=vendor/nist/newcob.val.tar.gz
VAL=vendor/nist/raw/newcob.val
IMAGE="c2j-gnucobol:3"
FIXED_TIME="${FIXED_TIME:-2026-12-05 09:30:15}"
O=out/nist
WIN_ROOT="$(cygpath -m "$ROOT" 2>/dev/null || echo "$ROOT")"

[ -f "$TGZ" ] || { echo "$TGZ 가 없습니다 (머리말의 준비 참고)" >&2; exit 2; }
got="$(sha256sum "$TGZ" | cut -d' ' -f1)"
[ "$got" = "$SHA" ] || { echo "$TGZ SHA-256 불일치: $got" >&2; exit 2; }
if [ ! -f "$VAL" ]; then mkdir -p vendor/nist/raw && tar -xzf "$TGZ" -C vendor/nist/raw newcob.val; fi

echo "== [1/4] 묶음 나누기"
rm -rf "$O/src"
java -cp build/converter c2j.conv.Main nist-split --val "$VAL" --out "$O/src"
MODS=("$@")
[ ${#MODS[@]} -gt 0 ] || mapfile -t MODS < <(awk -F'\t' 'NR>1{print $2}' "$O/src/programs.tsv" | sort -u)
echo "모듈: ${MODS[*]}"

echo "== [2/4] 원본 컴파일·실행 (GnuCOBOL, Docker)"
mkdir -p "$O/cobol"
MSYS_NO_PATHCONV=1 docker run --rm -v "$WIN_ROOT:/proj" -w /proj -e FIXED_TIME="$FIXED_TIME" "$IMAGE" \
  bash scripts/nist-cobol.sh "/proj/$O/src" "/proj/$O/cobol" "${MODS[@]}"

echo "== [3/4] 변환·컴파일·실행 (Java)"
IFS=, ; MODLIST="${MODS[*]}"; unset IFS
java -cp build/converter c2j.conv.Main nist-java --src "$O/src" --out "$O/java" --runtime build/runtime \
  --modules "$MODLIST" --fixed-time "$FIXED_TIME" --threads 4

echo "== [4/4] 비교·집계"
java -cp build/harness c2j.harness.NistReport "$O" "$SHA" "$(git rev-parse --short HEAD 2>/dev/null || echo -)"
