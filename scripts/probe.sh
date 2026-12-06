#!/usr/bin/env bash
# 프로브 정답 만들기: harness/probes/<묶음>/*.cbl 을 원본 COBOL(GnuCOBOL 3.1.2, Docker)로 실행해
# SYSOUT 을 test-data/golden/probes/<묶음>/<프로그램>.txt 로 고정한다. JUnit(SpecProbeTest)이 변환 Java 출력과 바이트 비교한다.
# 원본 동작의 정답을 바꾸는 일이므로, 프로브 프로그램을 고쳤을 때만 다시 실행한다.
#
# 사용법: scripts/probe.sh <묶음>      예) scripts/probe.sh occurs
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
SET="$1"
IMAGE="c2j-gnucobol:3"
OUT="test-data/golden/probes/$SET"
WIN_ROOT="$(cygpath -m "$ROOT" 2>/dev/null || echo "$ROOT")"
mkdir -p "$OUT"
MSYS_NO_PATHCONV=1 docker run --rm -v "$WIN_ROOT:/proj" -w /tmp -e SET="$SET" "$IMAGE" bash -c '
  set -e
  for src in /proj/harness/probes/$SET/*.cbl; do
    name=$(basename "$src" .cbl)
    cobc -x -fsign=EBCDIC -I /proj/harness/probes/$SET -o "$name" "$src"
    set +e
    ./"$name" > "/proj/test-data/golden/probes/$SET/$name.txt" 2> "$name.err"
    rc=$?
    set -e
    echo "$name rc=$rc $(wc -c < /proj/test-data/golden/probes/$SET/$name.txt) bytes"
    [ "$rc" = 0 ] || { cat "$name.err"; exit 1; }
  done
'
