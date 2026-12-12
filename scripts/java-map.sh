#!/usr/bin/env bash
# 전환된 Java 시스템 지도 (Floorplan, MIT, vendor/floorplan 에 v0.11.0).
#   변환기로 COBOL 프로그램을 Java 로 바꿔 한 저장소(out/java-map/app)로 모으고,
#   변환기가 아는 사실(원본 위치·문단·데이터셋 읽기/쓰기·CALL·동등성 검증 결과)로
#   지도 파일(architecture.json·descriptions)을 만든 뒤 Floorplan 으로 지도를 빌드한다.
#   AI(LLM)를 부르지 않고 외부로 아무것도 보내지 않는다.
# 사용법: scripts/java-map.sh          지도 만들기 → out/java-map/app/floorplan/index.html
#         scripts/java-map.sh --serve  만든 뒤 http://127.0.0.1:8796/ 에서 정적 파일로 연다 (PORT=… 로 바꿈)
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
FP=vendor/floorplan/skills/floorplan
[ -f "$FP/scripts/build.mjs" ] || { echo "vendor/floorplan 이 없습니다. docs/java-map.md 의 받기 절차를 보세요." >&2; exit 2; }
[ -d build/converter ] || ./scripts/build.sh

# 새 지도는 옆 폴더에 만들고 모두 성공했을 때만 바꿔 넣는다 (실패하면 이전 지도가 그대로 남는다)
OUT="${JAVA_MAP_OUT:-out/java-map}"
NEW="$OUT.new"
APP=$NEW/app
META=$NEW/meta
rm -rf "$NEW" && mkdir -p "$APP" "$META"
echo "STEP 1/5 변환본 다시 만들기"

CD=vendor/carddemo/app
# 이름 | 원본 | 카피북 폴더 | Java 패키지 | 지도 저장소 안 위치
PROGRAMS="
CBACT01C|$CD/cbl/CBACT01C.cbl|$CD/cpy|carddemo.batch|batch/carddemo
CBACT02C|$CD/cbl/CBACT02C.cbl|$CD/cpy|carddemo.batch|batch/carddemo
CBACT03C|$CD/cbl/CBACT03C.cbl|$CD/cpy|carddemo.batch|batch/carddemo
CBACT04C|$CD/cbl/CBACT04C.cbl|$CD/cpy|carddemo.batch|batch/carddemo
CBCUS01C|$CD/cbl/CBCUS01C.cbl|$CD/cpy|carddemo.batch|batch/carddemo
CBTRN01C|$CD/cbl/CBTRN01C.cbl|$CD/cpy|carddemo.batch|batch/carddemo
CBTRN02C|$CD/cbl/CBTRN02C.cbl|$CD/cpy|carddemo.batch|batch/carddemo
CBTRN03C|$CD/cbl/CBTRN03C.cbl|$CD/cpy|carddemo.batch|batch/carddemo
CBSTM03B|$CD/cbl/CBSTM03B.CBL|$CD/cpy|carddemo.batch|batch/carddemo
INTCALC|samples/bankint/cbl/INTCALC.cbl|samples/bankint/cpy|bank.batch|batch/bank
AUTHSVC|samples/signon/cbl/AUTHSVC.cbl|samples/signon/cpy|signon.cobol|signon/cobol
SIGNBAT|samples/signon/cbl/SIGNBAT.cbl|samples/signon/cpy|signon.cobol|signon/cobol
"
: > "$META/programs.tsv"
while IFS='|' read -r name src cpy pkg dir; do
  [ -n "$name" ] || continue
  mkdir -p "$APP/$dir/src"
  java -cp build/converter c2j.conv.Main convert --src "$src" --copy "$cpy" --out "$APP/$dir/src" --package "$pkg" > "$META/$name.convert.log"
  java -cp build/converter c2j.conv.Main files --src "$src" --copy "$cpy" --out "$META/$name.files.tsv" > /dev/null
  cls="$(ls "$APP/$dir/src/${pkg//.//}" | grep -ix "${name}.java")"
  printf '%s\t%s\t%s\t%s\n' "$name" "$src" "$dir/src/${pkg//.//}/$cls" "$pkg" >> "$META/programs.tsv"
done <<< "$PROGRAMS"

echo "STEP 2/5 서버·화면·런타임 모으기"
# 변환본을 부르는 서버·화면과 공용 런타임 (원본 그대로 복사)
mkdir -p "$APP/signon/server/src" "$APP/signon/web" "$APP/runtime/src"
cp -r samples/signon/server/src/main/java/. "$APP/signon/server/src/"
cp samples/signon/web/* "$APP/signon/web/"
cp -r runtime/src/main/java/. "$APP/runtime/src/"

echo "STEP 3/5 동등성 기록 붙이기"
# 동등성 검증 기록 (scripts/verify.sh 의 report.json). VERIFY_DIRS 로 다른 checkout 의 기록도 읽는다 (공백 구분)
: > "$META/runs.tsv"
for r in $(for v in ${VERIFY_DIRS:-out/verify}; do ls "$v"/*/*/report.json 2>/dev/null; done); do
  [ -f "$r" ] || continue
  prog="$(basename "$(dirname "$(dirname "$r")")")"; ds="$(basename "$(dirname "$r")")"
  case "$r" in /*|?:*) abs="$r" ;; *) abs="$ROOT/$r" ;; esac
  printf '%s\t%s\t%s\n' "$prog" "$ds" "$(cygpath -m "$abs" 2>/dev/null || echo "$abs")" >> "$META/runs.tsv"
done

# Floorplan 은 git 이 아는 파일만 읽는다
( cd "$APP" && git init -q && git config core.autocrlf false && git add -A && git -c user.name=c2j -c user.email=c2j@localhost commit -qm "converted java" )

echo "STEP 4/5 지도 빌드"
export FLOORPLAN_UNATTENDED=1
node harness/java-map/make-map.mjs "$APP" "$META" harness/java-map/labels.json
node "$FP/scripts/scan.mjs" --unattended "$APP" > "$META/scan.txt"
node "$FP/scripts/build.mjs" --unattended --json "$APP" > "$META/build.json"
node -e '
const r = JSON.parse(require("fs").readFileSync(process.argv[1], "utf8"));
const d = r.descriptions || {};
console.log(`map ${r.ok ? "ok" : "FAILED"}: parts ${(r.nodes || []).length}, files ${r.files ? r.files.total : "?"} (unassigned ${r.files ? r.files.unassigned : "?"}), links ${r.links ? r.links.total : "?"}, described ${d.files ? d.files.described + "/" + d.files.total : "?"}`);
for (const e of r.errors || []) console.log("  error: " + e);
for (const w of r.warnings || []) console.log("  warning: " + w);
if (!r.ok) process.exit(1);
' "$META/build.json"
echo "STEP 5/5 지도 점검"
JAVA_MAP_DIR="$NEW" node --test harness/java-map/make-map.test.mjs > "$META/test.txt" 2>&1 || { cat "$META/test.txt"; exit 1; }
grep -E "(pass|fail) [0-9]" "$META/test.txt" | tr "\n" " "; echo
rm -rf "$OUT" && mv "$NEW" "$OUT"
APP=$OUT/app
echo "지도: $APP/floorplan/index.html"

if [ "${1:-}" = "--serve" ]; then
  # Floorplan 의 serve.mjs 는 질문을 Claude CLI·Codex 로 보내므로 쓰지 않는다. 정적 파일로만 연다
  echo "http://127.0.0.1:${PORT:-8796}/"
  exec python -m http.server "${PORT:-8796}" --bind 127.0.0.1 --directory "$APP/floorplan"
fi
