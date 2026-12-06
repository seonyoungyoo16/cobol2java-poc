#!/usr/bin/env bash
# 컴파일 옵션 프로브 정답 만들기 (docs/spec/compile-options.md CO-02).
# harness/probes/options/variants.tsv 의 (프로브, 변형, 옵션) 마다 원본 COBOL 을 그 옵션에 해당하는
# GnuCOBOL 플래그(c2j options-flags)로 컴파일·실행해 test-data/golden/probes/options/<프로브>.<변형>.txt 로 고정한다.
# OptionsProbeTest 가 같은 옵션으로 변환한 Java 출력과 바이트 비교한다.
#
# 사용법: scripts/probe-options.sh
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
IMAGE="c2j-gnucobol:3"
SET=harness/probes/options
OUT=test-data/golden/probes/options
WIN_ROOT="$(cygpath -m "$ROOT" 2>/dev/null || echo "$ROOT")"
mkdir -p "$OUT"
JOBS=""
while IFS=$'\t' read -r probe variant opts; do
  [[ -z "$probe" || "$probe" == \#* ]] && continue
  flags=""
  [ -n "$opts" ] && flags="$(java -cp build/converter c2j.conv.Main options-flags "$opts" 2>/dev/null)"
  JOBS+="$probe|$variant|$flags"$'\n'
  printf '%-8s %-8s %-45s -> %s\n' "$probe" "$variant" "${opts:-(default)}" "${flags:-(none)}"
done < "$SET/variants.tsv"
MSYS_NO_PATHCONV=1 docker run --rm -v "$WIN_ROOT:/proj" -w /tmp -e JOBS="$JOBS" "$IMAGE" bash -c '
  set -e
  while IFS="|" read -r probe variant flags; do
    [ -z "$probe" ] && continue
    exe="$probe.$variant"
    cobc -x -fsign=EBCDIC $flags -o "$exe" "/proj/harness/probes/options/$probe.cbl"
    out="/proj/test-data/golden/probes/options/$probe.$variant.txt"
    set +e
    ./"$exe" > "$out" 2> "$exe.err"
    rc=$?
    set -e
    echo "$probe.$variant rc=$rc $(wc -c < "$out") bytes"
    [ "$rc" = 0 ] || { cat "$exe.err"; exit 1; }
  done <<< "$JOBS"
'
