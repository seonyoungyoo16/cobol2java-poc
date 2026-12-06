#!/usr/bin/env bash
# 범용 동등성 검증: 프로그램 하나를 원본 COBOL(GnuCOBOL, Docker)과 변환된 Java로 같은 입력에 실행하고 산출물을 바이트 단위로 비교한다.
# 파일 구성은 변환기의 `files` 명령으로 소스에서 읽는다 (SELECT/FD/OPEN 모드).
#
# 사용법: scripts/verify.sh <프로그램> <데이터셋 이름> <입력 폴더>
#   입력 폴더에 없는 파일은 CardDemo 원본 데이터(vendor/carddemo/app/data/ASCII)에서 가져온다.
#   PARM 환경변수: PROCEDURE DIVISION USING 프로그램에 넘길 JCL PARM (기본 2022071800)
#   MISSING 환경변수: 실행 직전에 지울 DD 이름(공백 구분). 파일이 없을 때의 오류·ABEND 경로를 비교한다. 예) MISSING=CUSTFILE
#   CALL 'CEE3ABD'(LE ABEND)는 원본 쪽에 harness/cobol/CEE3ABD.cbl 스텁을 써서 "반환 코드 16"으로 맞춘다 (Java 런타임과 같은 규칙).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
PROG="$1"
NAME="$2"
IN="$3"
PARM="${PARM:-2022071800}"
MISSING="${MISSING:-}"
FIXED_TIME="${FIXED_TIME:-2026-12-05 09:30:15}"
IMAGE="c2j-gnucobol:3"
CD=vendor/carddemo/app
ASCII="$CD/data/ASCII"
W="out/verify/$PROG/$NAME"
WIN_ROOT="$(cygpath -m "$ROOT" 2>/dev/null || echo "$ROOT")"

# ASSIGN(DD) 이름 → CardDemo 데이터 파일. 목록에 없으면 빈 파일.
data_file() {
  case "$1" in
    CARDFILE) echo carddata ;; XREFFILE) echo cardxref ;; CUSTFILE) echo custdata ;;
    ACCTFILE) echo acctdata ;; DALYTRAN) echo dailytran ;; TCATBALF) echo tcatbal ;;
    DISCGRP) echo discgrp ;; *) echo "" ;;
  esac
}

rm -rf "$W"
mkdir -p "$W/input" "$W/cobol" "$W/java"
SPEC="$W/files.tsv"
java -cp build/converter c2j.conv.Main files --src "$CD/cbl/$PROG.cbl" --copy "$CD/cpy" --out "$SPEC"
echo "$IN" > "$W/input-dir.txt"
[ -n "$MISSING" ] && echo "$MISSING" > "$W/missing.txt"

COB_ENV=""      # 원본 쪽 DD 환경
JAVA_ENV=()     # 변환본 쪽 DD 환경
COMPARE=(SYSOUT.txt:0 rc.txt:0)
UNLOAD_COPY=()  # Java 쪽: 인덱스 파일 → 비교용 고정 길이 파일
USING=NOUSING
while IFS=$'\t' read -r fname assign org access reclen key alts modes using; do
  USING="$using"
  base="$(data_file "$assign")"
  src=""
  if [ -n "$base" ]; then
    if [ -f "$IN/$base.txt" ]; then src="$IN/$base.txt"; else src="$ASCII/$base.txt"; fi
  fi
  txt="$W/input/$assign.txt"
  if [[ "$modes" == *INPUT* || "$modes" == *I-O* ]]; then
    if [ -n "$src" ]; then tr -d '\r' < "$src" > "$txt"; else : > "$txt"; fi
  fi
  case "$org" in
    INDEXED)
      COB_ENV+=" DD_${assign}IN=../input/$assign.txt DD_${assign}=$assign.ksds DD_${assign}OUT=$assign.dat"
      JAVA_ENV+=("DD_${assign}=$assign.ksds")
      if [[ "$modes" == *INPUT* || "$modes" == *I-O* ]]; then
        alt_args=()
        [ "$alts" != "-" ] && IFS=',' read -ra alt_args <<< "$alts"
        java -cp build/runtime c2j.rt.tools.Repro "$txt" "$W/java/$assign.ksds" "$reclen" "${key%%:*}" "${key##*:}" "${alt_args[@]}" < /dev/null
      fi
      if [[ "$modes" == *I-O* || "$modes" == *OUTPUT* ]]; then
        COMPARE+=("$assign.dat:$reclen"); UNLOAD_COPY+=("$assign")
      fi
      ;;
    SEQUENTIAL|LINE_SEQUENTIAL)
      dat="$assign.dat"
      if [[ "$modes" == *INPUT* || "$modes" == *I-O* ]]; then
        if [ "$org" = SEQUENTIAL ]; then
          python harness/to_fixed.py "$txt" "$W/input/$dat" "$reclen"
        else
          cp "$txt" "$W/input/$dat"
        fi
        COB_ENV+=" DD_${assign}=../input/$dat"
        JAVA_ENV+=("DD_${assign}=../input/$dat")
      else
        COB_ENV+=" DD_${assign}=$dat"
        JAVA_ENV+=("DD_${assign}=$dat")
        [ "$org" = SEQUENTIAL ] && COMPARE+=("$dat:$reclen") || COMPARE+=("$dat:0")
      fi
      ;;
  esac
done < "$SPEC"
python harness/gen_ksds_utils.py "$SPEC" "$W/cobol/gen"

# 어셈블러 서브프로그램은 harness/cobol 의 COBOL 이식본을 원본·Java 양쪽에 같이 붙인다 (그 프로그램 자체는 검증 대상이 아님)
STUBS=""
for s in COBDATFT; do
  grep -q "CALL '$s'" "$CD/cbl/$PROG.cbl" && STUBS+=" $s"
done
[ -n "$STUBS" ] && echo "$STUBS" > "$W/stubs.txt"

echo "== [1/4] 원본 COBOL 실행 (GnuCOBOL, Docker) — $PROG"
MSYS_NO_PATHCONV=1 docker run --rm -v "$WIN_ROOT:/proj" -w "/proj/$W/cobol" \
  -e PROG="$PROG" -e STUBS="$STUBS" -e PARM="$PARM" -e FIXED_TIME="$FIXED_TIME" -e USING="$USING" -e COB_ENV="$COB_ENV" -e MISSING="$MISSING" "$IMAGE" bash -c '
  set -e
  OPT="-fsign=EBCDIC"
  export $COB_ENV
  cobc -x -free $OPT -o ksdsload gen/KSDSLOAD.cbl
  cobc -x -free $OPT -o ksdsunld gen/KSDSUNLD.cbl
  cobc -m $OPT -o CEE3ABD.so /proj/harness/cobol/CEE3ABD.cbl
  for s in $STUBS; do cobc -m $OPT -o "$s.so" "/proj/harness/cobol/$s.cbl"; done
  # ASSIGN 이름은 메인프레임처럼 DD 이름으로 해석한다. 기본값(dynamic)은 ASSIGN 이름을 암묵 변수로 만들어
  # 서브프로그램을 부르는 프로그램이 끝날 때 SIGSEGV 가 난다 (CBACT01C → COBDATFT, GnuCOBOL 3.1.2 실측)
  OPT="$OPT -fassign-clause=external"
  if [ "$USING" = USING ]; then
    cobc -x $OPT -o runparm /proj/harness/cobol/RUNPARM.cbl
    cobc -m $OPT -I /proj/vendor/carddemo/app/cpy -o $PROG.so /proj/vendor/carddemo/app/cbl/$PROG.cbl
    RUN="./runparm $PROG $PARM"
  else
    cobc -x $OPT -I /proj/vendor/carddemo/app/cpy -o prog /proj/vendor/carddemo/app/cbl/$PROG.cbl
    RUN="./prog"
  fi
  ./ksdsload > load.log
  for m in $MISSING; do rm -f "$m.ksds" "../input/$m.dat"; echo "removed $m"; done
  set +e
  COB_LIBRARY_PATH=. FAKETIME="$FIXED_TIME" LD_PRELOAD=/usr/lib/x86_64-linux-gnu/faketime/libfaketime.so.1 \
    $RUN > SYSOUT.txt 2> stderr.txt
  echo $? > rc.txt
  set -e
  ./ksdsunld
  cat load.log
  echo "cobol rc=$(cat rc.txt)"
'

echo "== [2/4] 변환 (COBOL → Java)"
java -cp build/converter c2j.conv.Main convert --src "$CD/cbl/$PROG.cbl" --copy "$CD/cpy" --out "$W/java/src" --package carddemo.batch
JSRC="$(ls "$W"/java/src/carddemo/batch/*.java)"
CLS="$(basename "$JSRC" .java)"
for s in $STUBS; do
  java -cp build/converter c2j.conv.Main convert --src "harness/cobol/$s.cbl" --copy "$CD/cpy" --out "$W/java/src" --package carddemo.batch
done
javac -encoding UTF-8 -cp build/runtime -d "$W/java/classes" "$W"/java/src/carddemo/batch/*.java

echo "== [3/4] 변환된 Java 실행 — carddemo.batch.$CLS"
CP="$(cygpath -w "$ROOT/build/runtime" 2>/dev/null || echo "$ROOT/build/runtime");$(cygpath -w "$ROOT/$W/java/classes" 2>/dev/null || echo "$ROOT/$W/java/classes")"
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) ;; *) CP="${CP//;/:}" ;; esac
ARGS=()
[ "$USING" = USING ] && ARGS=(--parm "$PARM")
(
  cd "$W/java"
  for m in $MISSING; do rm -f "$m.ksds"; done
  set +e
  env "${JAVA_ENV[@]}" C2J_FIXED_TIME="$FIXED_TIME" java -Duser.timezone=UTC -cp "$CP" "carddemo.batch.$CLS" "${ARGS[@]}" > SYSOUT.txt 2> stderr.txt
  echo $? > rc.txt
  set -e
  for a in "${UNLOAD_COPY[@]}"; do cp "$a.ksds" "$a.dat"; done
  echo "java rc=$(cat rc.txt)"
)

echo "== [4/4] 산출물 비교"
java -cp build/harness c2j.harness.Compare "$PROG/$NAME" "$W/cobol" "$W/java" "$W/report.md" "${COMPARE[@]}"
