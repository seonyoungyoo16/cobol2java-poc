#!/usr/bin/env bash
# 운영(z/OS) 3자 비교: capture-jcl 로 만든 Job 을 운영에서 돌려 받은 스냅샷(수집 폴더)을 들여와
#   실행 전 스냅샷 → 원본 COBOL(GnuCOBOL)·변환 Java 입력으로 동등성 검증(verify.sh)
#   실행 뒤 스냅샷 → 운영 결과로 두고 원본·변환본 산출물과 비교 (threeway.json)
#
# 사용법: scripts/zos-verify.sh <프로그램> <수집 폴더> [데이터셋 이름, 기본 zos]
#   수집 폴더: capture.tsv·capture.json·layout/ (capture-jcl 산출물) + pre/<DD>.ebc·post/<DD>.ebc (바이너리 전송)
#              + 선택: SYSOUT.txt(원 Job 스풀 텍스트), rc.txt(단계 조건 코드)
#   FIXED_TIME: 운영 실행 시각 (예 "2026-12-15 23:10:00"). 날짜·시각을 찍는 프로그램은 맞춰야 운영과 같아진다.
#   CODEPAGE: capture.tsv 의 코드 페이지 대신 쓸 것 (예 IBM933)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
source "$ROOT/scripts/data-files.sh"
PROG="$1"
CAP="$2"
NAME="${3:-zos}"
OUT="out/zos/$PROG/$NAME"
rm -rf "$OUT"; mkdir -p "$OUT/dataset"
set +e
java -cp build/runtime c2j.rt.tools.ZosImport "$CAP" "$OUT" ${CODEPAGE:-}
IRC=$?
set -e
[ "$IRC" -eq 2 ] && { echo "zos-verify: 받은 파일이 없거나 레코드 길이가 맞지 않습니다 ($OUT/zos-import.json)" >&2; exit 2; }
[ "$IRC" -eq 3 ] && echo "zos-verify: 코드 페이지 규칙에 맞지 않는 바이트가 있습니다 (zos-import.json 의 firstIssues)"
for f in "$OUT"/input/*; do
  [ -f "$f" ] || continue
  dd="$(basename "$f")"; ext="${dd##*.}"; dd="${dd%.*}"
  base="$(data_file "$dd")"
  [ -n "$base" ] || base="$(echo "$dd" | tr 'A-Z' 'a-z')"
  cp "$f" "$OUT/dataset/$base.$ext"
done
set +e
ONLY_INPUT=1 ./scripts/verify.sh "$PROG" "$NAME" "$OUT/dataset"
VRC=$?
set -e
RUN="out/verify/$PROG/$NAME"
[ -f "$RUN/report.json" ] || { echo "zos-verify: 검증 실행이 끝나지 않았습니다" >&2; exit 2; }
cp "$OUT/zos-import.json" "$RUN/zos-import.json"
[ -f "$CAP/capture.json" ] && cp "$CAP/capture.json" "$RUN/capture.json"
set +e
java -cp build/harness c2j.harness.ThreeWay "$RUN" "$OUT/expected"
TRC=$?
set -e
[ "$VRC" -ne 0 ] && exit "$VRC"
exit "$TRC"
