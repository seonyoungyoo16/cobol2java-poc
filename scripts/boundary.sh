#!/usr/bin/env bash
# 분기 경계 입력 생성 + 검증: 순차 입력 파일에 "첫 레코드에서 한 필드만 바꾼" 레코드를 붙인 데이터셋을 만들고
# 그 데이터셋으로 동등성 검증(verify.sh)을 돌린다. 근거는 out/boundary/<프로그램>/boundary.json.
#
# 사용법: scripts/boundary.sh <프로그램> [기준 입력 폴더] [데이터셋 이름]
#   기준 입력 폴더: 바꿀 순차 입력 파일을 읽을 곳 (기본 CardDemo ASCII). 그 밖의 파일은 verify.sh 규칙대로 읽는다.
#   데이터셋 이름: 기본 boundary. 결과는 out/verify/<프로그램>/<이름>/ (커버리지·처음 갈라진 곳 포함)
#   OPTIONS·APP 환경변수는 verify.sh 와 같다.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
source "$ROOT/scripts/data-files.sh"
PROG="$1"
CD="${APP:-vendor/carddemo/app}"
BASE="${2:-$CD/data/ASCII}"
NAME="${3:-boundary}"
OUT="out/boundary/$PROG"
CONV_OPTS=()
[ -n "${OPTIONS:-}" ] && CONV_OPTS=(--options "$OPTIONS")

rm -rf "$OUT"; mkdir -p "$OUT"
java -cp build/converter c2j.conv.Main files --src "$CD/cbl/$PROG.cbl" --copy "$CD/cpy" --out "$OUT/files.tsv" "${CONV_OPTS[@]}"
INPUTS=()
while IFS=$'\t' read -r fname assign org access reclen key alts modes using; do
  [[ "$org" == SEQUENTIAL || "$org" == LINE_SEQUENTIAL ]] || continue
  [[ "$modes" == *INPUT* ]] || continue
  base="$(data_file "$assign")"
  [ -n "$base" ] || continue
  src=""
  if [ -f "$BASE/$base.txt" ]; then src="$BASE/$base.txt"; elif [ -f "$CD/data/ASCII/$base.txt" ]; then src="$CD/data/ASCII/$base.txt"; fi
  [ -n "$src" ] && INPUTS+=(--input "$assign=$src")
done < "$OUT/files.tsv"
if [ ${#INPUTS[@]} -eq 0 ]; then
  echo "boundary: $PROG 에 바꿀 순차 입력 파일이 없습니다 (인덱스 파일만 읽는 프로그램)" >&2
  exit 3
fi
java -cp build/converter c2j.conv.Main boundary --src "$CD/cbl/$PROG.cbl" --copy "$CD/cpy" "${INPUTS[@]}" --out "$OUT/input" "${CONV_OPTS[@]}"
mv "$OUT/input/boundary.json" "$OUT/boundary.json"
set +e
./scripts/verify.sh "$PROG" "$NAME" "$OUT/input"
RC=$?
set -e
cp "$OUT/boundary.json" "out/verify/$PROG/$NAME/boundary.json"
exit $RC
