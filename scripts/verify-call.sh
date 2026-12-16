#!/usr/bin/env bash
# 서브프로그램 동등성 검증: 드라이버 COBOL 이 CALL 로 부르는 프로그램을 원본(GnuCOBOL, Docker)과 변환된 Java 로
# 같은 입력에 실행하고 SYSOUT·종료 코드를 바이트 단위로 비교한다. 드라이버도 같은 변환기로 변환해 실행한다.
#
# 사용법: scripts/verify-call.sh <드라이버.cbl> <서브프로그램> <데이터셋 이름> [입력 폴더]
#   예) scripts/verify-call.sh harness/drivers/DRV03B.cbl CBSTM03B carddemo
#   입력 폴더에 없는 파일은 CardDemo 원본 데이터(vendor/carddemo/app/data/ASCII)에서 가져온다.
#   TRNXFILE 은 CREASTMT.JCL 의 SORT 규칙(harness/make_trnxfl.py)으로 거래 파일(dailytran)에서 만든다.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
DRIVER="$1"
PROG="$2"
NAME="$3"
IN="${4:-vendor/carddemo/app/data/ASCII}"
IMAGE="c2j-gnucobol:3"
# OPTIONS: 컴파일 옵션 프로필 (docs/spec/compile-options.md). 변환은 --options 로, 원본은 같은 뜻의 GnuCOBOL 플래그로 컴파일한다.
OPTIONS="${OPTIONS:-}"
CONV_OPTS=()
GC_FLAGS=""
if [ -n "$OPTIONS" ]; then
  CONV_OPTS=(--options "$OPTIONS")
  GC_FLAGS="$(java -cp build/converter c2j.conv.Main options-flags "$OPTIONS")"
fi
CD=vendor/carddemo/app
ASCII="$CD/data/ASCII"
W="out/verify/$PROG/$NAME"
WIN_ROOT="$(cygpath -m "$ROOT" 2>/dev/null || echo "$ROOT")"
DRV="$(basename "$DRIVER" | sed 's/\.[^.]*$//')"
SRC="$(ls "$CD"/cbl/"$PROG".[cC][bB][lL])"

data_file() {
  case "$1" in
    CARDFILE) echo carddata ;; XREFFILE) echo cardxref ;; CUSTFILE) echo custdata ;;
    ACCTFILE) echo acctdata ;; DALYTRAN|TRNXFILE) echo dailytran ;; TCATBALF) echo tcatbal ;;
    DISCGRP) echo discgrp ;; *) echo "" ;;
  esac
}

rm -rf "$W"
mkdir -p "$W/input" "$W/cobol" "$W/java"
SPEC="$W/files.tsv"
java -cp build/converter c2j.conv.Main files --src "$SRC" --copy "$CD/cpy" --out "$SPEC" "${CONV_OPTS[@]}"
if [ -n "$OPTIONS" ]; then echo "options: $OPTIONS" > "$W/options.txt"; echo "gnucobol: $GC_FLAGS" >> "$W/options.txt"; fi
echo "$IN" > "$W/input-dir.txt"
echo "$DRIVER" > "$W/driver.txt"
{
  printf 'program\t%s\n' "$SRC"
  printf 'driver\t%s\n' "$DRIVER"
} > "$W/evidence-sources.tsv"
java -cp build/converter c2j.conv.Main deps --src "$SRC" "$DRIVER" --copy "$CD/cpy" --out "$W/deps.txt"
sed 's/^/copybook\t/' "$W/deps.txt" >> "$W/evidence-sources.tsv"
: > "$W/dataset-files.txt"

COB_ENV=""
JAVA_ENV=()
while IFS=$'\t' read -r fname assign org access reclen key alts modes using; do
  base="$(data_file "$assign")"
  src=""
  if [ -n "$base" ]; then
    if [ -f "$IN/$base.txt" ]; then src="$IN/$base.txt"; else src="$ASCII/$base.txt"; fi
  fi
  txt="$W/input/$assign.txt"
  [ -n "$src" ] && echo "$src" >> "$W/dataset-files.txt"
  if [ "$assign" = TRNXFILE ]; then
    python harness/make_trnxfl.py "$src" "$txt"
  elif [ -n "$src" ]; then
    tr -d '\r' < "$src" > "$txt"
  else
    : > "$txt"
  fi
  [ "$org" = INDEXED ] || { echo "only INDEXED files are handled here: $assign ($org)"; exit 2; }
  COB_ENV+=" DD_${assign}IN=../input/$assign.txt DD_${assign}=$assign.ksds"
  JAVA_ENV+=("DD_${assign}=$assign.ksds")
  alt_args=()
  [ "$alts" != "-" ] && IFS=',' read -ra alt_args <<< "$alts"
  java -cp build/runtime c2j.rt.tools.Repro "$txt" "$W/java/$assign.ksds" "$reclen" "${key%%:*}" "${key##*:}" "${alt_args[@]}" < /dev/null
done < "$SPEC"
python harness/gen_ksds_utils.py "$SPEC" "$W/cobol/gen"

echo "== [1/4] 원본 COBOL 실행 (GnuCOBOL, Docker) — $DRV → $PROG"
MSYS_NO_PATHCONV=1 docker run --rm -v "$WIN_ROOT:/proj" -w "/proj/$W/cobol" \
  -e PROG="$PROG" -e DRV="$DRV" -e DRIVER="$DRIVER" -e SRC="$SRC" -e COB_ENV="$COB_ENV" -e GC_FLAGS="$GC_FLAGS" "$IMAGE" bash -c '
  set -e
  # 탭 들여쓰기 카피북(CUSTREC.cpy)은 변환기(Lexer: 탭→공백 4)와 같은 폭으로 읽는다
  OPT="-fsign=EBCDIC -ftab-width=4"
  export $COB_ENV
  cobc -x -free $OPT -o ksdsload gen/KSDSLOAD.cbl
  # ASSIGN 이름은 메인프레임처럼 DD 이름으로 해석한다 (기본값 dynamic 은 ASSIGN 이름을 암묵 변수로 만들어
  # USING 이 있는 피호출 프로그램에서 두 번째 CALL 부터 SIGSEGV 가 난다: GnuCOBOL 3.1.2 실측)
  OPT="$OPT -fassign-clause=external $GC_FLAGS"  # 드라이버와 서브프로그램 모두 같은 옵션
  cobc -m $OPT -I /proj/vendor/carddemo/app/cpy -o $PROG.so /proj/$SRC
  cobc -x $OPT -o drv /proj/$DRIVER
  ./ksdsload > load.log
  set +e
  COB_LIBRARY_PATH=. ./drv > SYSOUT.txt 2> stderr.txt
  echo $? > rc.txt
  set -e
  cat load.log
  echo "cobol rc=$(cat rc.txt)"
'

echo "== [2/4] 변환 (COBOL → Java): $PROG, $DRV"
java -cp build/converter c2j.conv.Main convert --src "$SRC" --copy "$CD/cpy" --out "$W/java/src" --package carddemo.batch "${CONV_OPTS[@]}"
java -cp build/converter c2j.conv.Main convert --src "$DRIVER" --copy "$CD/cpy" --out "$W/java/src" --package carddemo.batch "${CONV_OPTS[@]}"
javac -encoding UTF-8 -cp build/runtime -d "$W/java/classes" "$W"/java/src/carddemo/batch/*.java
CLS="${DRV:0:1}$(echo "${DRV:1}" | tr "A-Z" "a-z")"

echo "== [3/4] 변환된 Java 실행 — carddemo.batch.$CLS"
CP="$(cygpath -w "$ROOT/build/runtime" 2>/dev/null || echo "$ROOT/build/runtime");$(cygpath -w "$ROOT/$W/java/classes" 2>/dev/null || echo "$ROOT/$W/java/classes")"
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) ;; *) CP="${CP//;/:}" ;; esac
(
  cd "$W/java"
  set +e
  env "${JAVA_ENV[@]}" java -cp "$CP" "carddemo.batch.$CLS" > SYSOUT.txt 2> stderr.txt
  echo $? > rc.txt
  set -e
  echo "java rc=$(cat rc.txt)"
)

echo "== [4/4] 산출물 비교"
set +e
java -cp build/harness c2j.harness.Compare "$PROG/$NAME" "$W/cobol" "$W/java" "$W/report.md" SYSOUT.txt:0 rc.txt:0
CMP=$?
set -e
IMG_ID="$(docker image inspect -f '{{.Id}}' "$IMAGE" 2>/dev/null || true)"
java -cp build/harness c2j.harness.Evidence "$W" "$PROG" "$NAME" "$OPTIONS" "$IMG_ID"
exit $CMP
