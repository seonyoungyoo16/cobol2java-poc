#!/usr/bin/env bash
# 범용 동등성 검증: 프로그램 하나를 원본 COBOL(GnuCOBOL, Docker)과 변환된 Java로 같은 입력에 실행하고 산출물을 바이트 단위로 비교한다.
# 파일 구성은 변환기의 `files` 명령으로 소스에서 읽는다 (SELECT/FD/OPEN 모드).
#
# 사용법: scripts/verify.sh <프로그램> <데이터셋 이름> <입력 폴더>
#   입력 폴더에 없는 파일은 CardDemo 원본 데이터(vendor/carddemo/app/data/ASCII)에서 가져온다.
#   PARM 환경변수: PROCEDURE DIVISION USING 프로그램에 넘길 JCL PARM (기본 2022071800)
#   MISSING 환경변수: 실행 직전에 지울 DD 이름(공백 구분). 파일이 없을 때의 오류·ABEND 경로를 비교한다. 예) MISSING=CUSTFILE
#   APP 환경변수: 소스 루트 (cbl/·cpy/·data/ASCII/). 기본 CardDemo(vendor/carddemo/app). 예) APP=samples/signon
#   SUBS 환경변수: 같이 컴파일·변환할 서브프로그램(APP/cbl, 공백 구분). 그 프로그램의 파일도 준비·비교한다. 예) SUBS=AUTHSVC
#   SUBSRC 환경변수: 서브프로그램 원본이 APP/cbl 밖에 있을 때 그 폴더(<이름>.cbl 또는 .cob, 카피북도 같은 폴더). 예) SUBSRC=vendor/taxe-fonciere/src
#   OPTIONS 환경변수: 컴파일 옵션 프로필 (docs/spec/compile-options.md)
#   TARGET_JDK 환경변수: 변환본(과 런타임 도구)만 이 JDK 로 컴파일·실행한다. 변환기·비교는 PATH 의 java. 예) TARGET_JDK=/opt/jdk8
#   CALL 'CEE3ABD'(LE ABEND)는 원본 쪽에 harness/cobol/CEE3ABD.cbl 스텁을 써서 "반환 코드 16"으로 맞춘다 (Java 런타임과 같은 규칙).
#   종료 코드: 0 모든 산출물 일치, 4 의도한 차이(다른 곳이 모두 문서화된 규칙으로 설명됨, harness IntendedDiff), 3 불일치, 2 입력 오류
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
TARGET_JDK="${TARGET_JDK:-}"
TJAVA=java
TJAVAC=javac
if [ -n "$TARGET_JDK" ]; then TJAVA="$TARGET_JDK/bin/java"; TJAVAC="$TARGET_JDK/bin/javac"; "$TJAVA" -version 2>&1 | head -1; fi
# OPTIONS: 컴파일 옵션 프로필 (docs/spec/compile-options.md). 변환은 --options 로, 원본은 같은 뜻의 GnuCOBOL 플래그로 컴파일한다.
OPTIONS="${OPTIONS:-}"
CONV_OPTS=()
GC_FLAGS=""
if [ -n "$OPTIONS" ]; then
  CONV_OPTS=(--options "$OPTIONS")
  GC_FLAGS="$(java -cp build/converter c2j.conv.Main options-flags "$OPTIONS")"
fi
CD="${APP:-vendor/carddemo/app}"
SUBS="${SUBS:-}"
SUBSRC="${SUBSRC:-}"
# 서브프로그램 원본 경로: SUBSRC/<이름>.cbl|.cob, 없으면 APP/cbl/<이름>.cbl
sub_src() {
  if [ -n "$SUBSRC" ]; then
    for e in cbl cob CBL COB; do [ -f "$SUBSRC/$1.$e" ] && { echo "$SUBSRC/$1.$e"; return; }; done
  fi
  echo "$CD/cbl/$1.cbl"
}
COPYS=(--copy "$CD/cpy")
[ -n "$SUBSRC" ] && COPYS+=(--copy "$SUBSRC")
ASCII="$CD/data/ASCII"
W="out/verify/$PROG/$NAME"
WIN_ROOT="$(cygpath -m "$ROOT" 2>/dev/null || echo "$ROOT")"

# ASSIGN(DD) 이름 → 데이터 파일 이름 (scripts/data-files.sh, boundary.sh 와 같이 쓴다)
source "$ROOT/scripts/data-files.sh"

rm -rf "$W"
mkdir -p "$W/input" "$W/cobol" "$W/java"
SPEC="$W/files.tsv"
java -cp build/converter c2j.conv.Main files --src "$CD/cbl/$PROG.cbl" "${COPYS[@]}" --out "$SPEC" "${CONV_OPTS[@]}"
USING="$(head -1 "$SPEC" | cut -f9)"
[ -n "$USING" ] || USING=NOUSING
for s in $SUBS; do
  java -cp build/converter c2j.conv.Main files --src "$(sub_src "$s")" "${COPYS[@]}" --out "$W/files-$s.tsv" "${CONV_OPTS[@]}"
  cat "$W/files-$s.tsv" >> "$SPEC"
done
[ -n "$SUBS" ] && echo "$SUBS" > "$W/subs.txt"
[ "$CD" != vendor/carddemo/app ] && echo "$CD" > "$W/app.txt"
[ -n "$SUBSRC" ] && echo "$SUBSRC" > "$W/subsrc.txt"
SUBPATHS=""
for s in $SUBS; do SUBPATHS+=" $(sub_src "$s")"; done
# 증거 스냅샷(evidence.json)용: 이 판정이 기대는 원본 파일 목록. 카피북은 변환기가 실제로 읽은 파일.
{
  printf 'program\t%s\n' "$CD/cbl/$PROG.cbl"
  for sp in $SUBPATHS; do printf 'subprogram\t%s\n' "$sp"; done
  printf 'harness\t%s\n' harness/cobol/CEE3ABD.cbl
  [ "$USING" = USING ] && printf 'harness\t%s\n' harness/cobol/RUNPARM.cbl
} > "$W/evidence-sources.tsv"
java -cp build/converter c2j.conv.Main deps --src "$CD/cbl/$PROG.cbl" $SUBPATHS "${COPYS[@]}" --out "$W/deps.txt"
sed 's/^/copybook\t/' "$W/deps.txt" >> "$W/evidence-sources.tsv"
: > "$W/dataset-files.txt"
if [ -n "$OPTIONS" ]; then echo "options: $OPTIONS" > "$W/options.txt"; echo "gnucobol: $GC_FLAGS" >> "$W/options.txt"; fi
echo "$IN" > "$W/input-dir.txt"
[ -n "$MISSING" ] && echo "$MISSING" > "$W/missing.txt"

COB_ENV=""      # 원본 쪽 DD 환경
JAVA_ENV=()     # 변환본 쪽 DD 환경
COMPARE=(SYSOUT.txt:0 rc.txt:0)
UNLOAD_COPY=()  # Java 쪽: 인덱스 파일 → 비교용 고정 길이 파일
while IFS=$'\t' read -r fname assign org access reclen key alts modes using; do
  base="$(data_file "$assign")"
  src=""
  if [ -n "$base" ]; then
    # ONLY_INPUT=1(운영 수집 데이터): 받은 폴더에 없으면 CardDemo 원본으로 채우지 않고 빈 파일로 둔다
    if [ -f "$IN/$base.txt" ]; then src="$IN/$base.txt"; elif [ -z "${ONLY_INPUT:-}" ] && [ -f "$ASCII/$base.txt" ]; then src="$ASCII/$base.txt"; fi
  fi
  txt="$W/input/$assign.txt"
  # 바이너리 고정 길이 입력(<이름>.dat, COMP-3·BINARY 가 든 레코드): 줄 단위 변환 없이 그대로 쓴다
  bin=""
  [ -n "$base" ] && [ -f "$IN/$base.dat" ] && bin="$IN/$base.dat"
  [ -n "$bin" ] && echo "$bin" >> "$W/dataset-files.txt"
  [ -z "$bin" ] && [ -n "$src" ] && echo "$src" >> "$W/dataset-files.txt"
  if [ -n "$bin" ]; then
    : > "$txt"
  elif [[ "$modes" == *INPUT* || "$modes" == *I-O* ]]; then
    if [ -n "$src" ]; then tr -d '\r' < "$src" > "$txt"; else : > "$txt"; fi
  fi
  case "$org" in
    INDEXED)
      COB_ENV+=" DD_${assign}IN=../input/$assign.txt DD_${assign}=$assign.ksds DD_${assign}OUT=$assign.dat"
      JAVA_ENV+=("DD_${assign}=$assign.ksds")
      if [[ "$modes" == *INPUT* || "$modes" == *I-O* ]]; then
        alt_args=()
        [ "$alts" != "-" ] && IFS=',' read -ra alt_args <<< "$alts"
        "$TJAVA" -cp build/runtime c2j.rt.tools.Repro "$txt" "$W/java/$assign.ksds" "$reclen" "${key%%:*}" "${key##*:}" "${alt_args[@]}" < /dev/null
      fi
      if [[ "$modes" == *I-O* || "$modes" == *OUTPUT* ]]; then
        COMPARE+=("$assign.dat:$reclen"); UNLOAD_COPY+=("$assign")
      fi
      ;;
    SEQUENTIAL|LINE_SEQUENTIAL)
      dat="$assign.dat"
      if [[ "$modes" == *INPUT* || "$modes" == *I-O* ]]; then
        if [ -n "$bin" ]; then
          size=$(wc -c < "$bin")
          [ $((size % reclen)) -eq 0 ] || { echo "$bin: $size bytes is not a multiple of $reclen" >&2; exit 2; }
          cp "$bin" "$W/input/$dat"
        elif [ "$org" = SEQUENTIAL ]; then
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
# 필드 단위 차이용 레코드 배치 (카피북). OCCURS·REDEFINES 가 있는 레코드는 만들지 않는다 (그 파일은 레코드 단위로만 비교)
java -cp build/converter c2j.conv.Main layout --src "$CD/cbl/$PROG.cbl" "${COPYS[@]}" --out "$W/layout" "${CONV_OPTS[@]}" > /dev/null 2>&1 || true

# 어셈블러 서브프로그램은 harness/cobol 의 COBOL 이식본을 원본·Java 양쪽에 같이 붙인다 (그 프로그램 자체는 검증 대상이 아님)
STUBS=""
for s in COBDATFT; do
  grep -q "CALL '$s'" "$CD/cbl/$PROG.cbl" && STUBS+=" $s"
done
[ -n "$STUBS" ] && echo "$STUBS" > "$W/stubs.txt"
for s in $STUBS; do printf 'stub\t%s\n' "harness/cobol/$s.cbl" >> "$W/evidence-sources.tsv"; done

echo "== [1/4] 원본 COBOL 실행 (GnuCOBOL, Docker) — $PROG"
MSYS_NO_PATHCONV=1 docker run --rm -v "$WIN_ROOT:/proj" -w "/proj/$W/cobol" \
  -e PROG="$PROG" -e CD="$CD" -e SUBS="$SUBS" -e SUBPATHS="$SUBPATHS" -e SUBSRC="$SUBSRC" -e STUBS="$STUBS" -e PARM="$PARM" -e FIXED_TIME="$FIXED_TIME" -e USING="$USING" -e COB_ENV="$COB_ENV" -e GC_FLAGS="$GC_FLAGS" -e MISSING="$MISSING" "$IMAGE" bash -c '
  set -e
  # 탭 들여쓰기 카피북(CUSTREC.cpy)은 변환기(Lexer: 탭→공백 4)와 같은 폭으로 읽는다
  OPT="-fsign=EBCDIC -ftab-width=4"
  export $COB_ENV
  cobc -x -free $OPT -o ksdsload gen/KSDSLOAD.cbl
  cobc -x -free $OPT -o ksdsunld gen/KSDSUNLD.cbl
  cobc -m $OPT -o CEE3ABD.so /proj/harness/cobol/CEE3ABD.cbl
  for s in $STUBS; do cobc -m $OPT $GC_FLAGS -o "$s.so" "/proj/harness/cobol/$s.cbl"; done
  # ASSIGN 이름은 메인프레임처럼 DD 이름으로 해석한다. 기본값(dynamic)은 ASSIGN 이름을 암묵 변수로 만들어
  # 서브프로그램을 부르는 프로그램이 끝날 때 SIGSEGV 가 난다 (CBACT01C → COBDATFT, GnuCOBOL 3.1.2 실측)
  OPT="$OPT -fassign-clause=external"
  POPT="$OPT $GC_FLAGS"  # 검증 대상 프로그램(과 같이 변환되는 서브프로그램)만 옵션을 받는다
  INC="-I /proj/$CD/cpy"
  [ -n "$SUBSRC" ] && INC="$INC -I /proj/$SUBSRC"
  for sp in $SUBPATHS; do s="$(basename "${sp%.*}")"; cobc -m $POPT $INC -o "$s.so" "/proj/$sp"; done
  if [ "$USING" = USING ]; then
    cobc -x $OPT -o runparm /proj/harness/cobol/RUNPARM.cbl
    cobc -m $POPT $INC -o $PROG.so /proj/$CD/cbl/$PROG.cbl
    RUN="./runparm $PROG $PARM"
  else
    cobc -x $POPT $INC -o prog /proj/$CD/cbl/$PROG.cbl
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
  # 커버리지: 같은 입력으로 추적(-ftraceall) 컴파일본을 cov/ 에서 한 번 더 돌린다. 비교 대상 실행은 건드리지 않는다
  (
    mkdir -p ../cov && cd ../cov && rm -f ./*
    if [ "$USING" = USING ]; then
      cobc -m $POPT -ftraceall $INC -o $PROG.so /proj/$CD/cbl/$PROG.cbl
      TRUN="../cobol/runparm $PROG $PARM"
    else
      cobc -x $POPT -ftraceall $INC -o prog /proj/$CD/cbl/$PROG.cbl
      TRUN="./prog"
    fi
    ../cobol/ksdsload > /dev/null
    for m in $MISSING; do rm -f "$m.ksds"; done
    COB_SET_TRACE=Y COB_TRACE_FILE=trace.txt COB_LIBRARY_PATH=.:../cobol FAKETIME="$FIXED_TIME" \
      LD_PRELOAD=/usr/lib/x86_64-linux-gnu/faketime/libfaketime.so.1 $TRUN > /dev/null 2>&1
    find . -maxdepth 1 -type f ! -name trace.txt -delete
  ) || echo "coverage trace skipped"
'

# 커버리지 지도(원본 문단·문장·분기)와 추적을 맞춰 coverage.json 을 만든다. 추적이 없으면 건너뛴다
if [ -s "$W/cov/trace.txt" ]; then
  java -cp build/converter c2j.conv.Main coverage-map --src "$CD/cbl/$PROG.cbl" "${COPYS[@]}" --out "$W/cov/map.tsv" "${CONV_OPTS[@]}" \
    && java -cp build/harness c2j.harness.Coverage "$W/cov/map.tsv" "$W/cov/trace.txt" "$W/coverage.json" \
    || echo "coverage skipped"
fi

echo "== [2/4] 변환 (COBOL → Java)"
java -cp build/converter c2j.conv.Main convert --src "$CD/cbl/$PROG.cbl" "${COPYS[@]}" --out "$W/java/src" --package carddemo.batch "${CONV_OPTS[@]}"
JSRC="$(ls "$W"/java/src/carddemo/batch/*.java)"
CLS="$(basename "$JSRC" .java)"
for s in $SUBS; do
  java -cp build/converter c2j.conv.Main convert --src "$(sub_src "$s")" "${COPYS[@]}" --out "$W/java/src" --package carddemo.batch "${CONV_OPTS[@]}"
done
for s in $STUBS; do
  java -cp build/converter c2j.conv.Main convert --src "harness/cobol/$s.cbl" --copy "$CD/cpy" --out "$W/java/src" --package carddemo.batch "${CONV_OPTS[@]}"
done
mkdir -p "$W/java/classes"   # JDK 8 javac 는 -d 폴더를 만들지 않는다
"$TJAVAC" -encoding UTF-8 -cp build/runtime -d "$W/java/classes" "$W"/java/src/carddemo/batch/*.java

# 처음 갈라진 곳을 찾을 추적 실행용으로 실행 전 인덱스 파일 상태를 남겨 둔다
rm -rf "$W/jtrace"; mkdir -p "$W/jtrace"
for k in "$W"/java/*.ksds; do [ -f "$k" ] && cp "$k" "$W/jtrace/"; done

echo "== [3/4] 변환된 Java 실행 — carddemo.batch.$CLS"
CP="$(cygpath -w "$ROOT/build/runtime" 2>/dev/null || echo "$ROOT/build/runtime");$(cygpath -w "$ROOT/$W/java/classes" 2>/dev/null || echo "$ROOT/$W/java/classes")"
PATHSEP=";"
case "$(uname -s)" in MINGW*|MSYS*|CYGWIN*) ;; *) CP="${CP//;/:}"; PATHSEP=":" ;; esac
ARGS=()
[ "$USING" = USING ] && ARGS=(--parm "$PARM")
(
  cd "$W/java"
  for m in $MISSING; do rm -f "$m.ksds"; done
  set +e
  env "${JAVA_ENV[@]}" C2J_FIXED_TIME="$FIXED_TIME" "$TJAVA" -Duser.timezone=UTC -cp "$CP" "carddemo.batch.$CLS" "${ARGS[@]}" > SYSOUT.txt 2> stderr.txt
  echo $? > rc.txt
  set -e
  for a in "${UNLOAD_COPY[@]}"; do cp "$a.ksds" "$a.dat"; done
  echo "java rc=$(cat rc.txt)"
)

echo "== [4/4] 산출물 비교"
set +e
java -cp build/harness c2j.harness.Compare "$PROG/$NAME" "$W/cobol" "$W/java" "$W/report.md" "${COMPARE[@]}"
CMP=$?
set -e
# 불일치면: 추적 호출을 넣은 Java 를 같은 입력으로 한 번 더 돌려 원본 추적과 실행 순서를 맞춘다 (처음 갈라진 문단·문장)
if [ "$CMP" -ne 0 ] && [ -s "$W/cov/trace.txt" ] && [ -s "$W/cov/map.tsv" ]; then
  (
    set +e
    java -cp build/converter c2j.conv.Main convert --src "$CD/cbl/$PROG.cbl" "${COPYS[@]}" --out "$W/jtrace/src" --package carddemo.batch --trace "${CONV_OPTS[@]}" > /dev/null \
      && mkdir -p "$W/jtrace/classes" && "$TJAVAC" -encoding UTF-8 -cp "build/runtime$PATHSEP$W/java/classes" -d "$W/jtrace/classes" "$W"/jtrace/src/carddemo/batch/*.java \
      && (
        cd "$W/jtrace"
        for m in $MISSING; do rm -f "$m.ksds"; done
        env "${JAVA_ENV[@]}" C2J_TRACE=trace.txt C2J_FIXED_TIME="$FIXED_TIME" "$TJAVA" -Duser.timezone=UTC \
          -cp "$(cygpath -w "$ROOT/$W/jtrace/classes" 2>/dev/null || echo "$ROOT/$W/jtrace/classes")$PATHSEP$CP" "carddemo.batch.$CLS" "${ARGS[@]}" > /dev/null 2>&1
        true
      ) \
      && java -cp build/harness c2j.harness.Divergence "$W/cov/map.tsv" "$W/cov/trace.txt" "$W/jtrace/trace.txt" "$W/report.json" "$W/divergence.json"
  ) || echo "divergence skipped"
fi
rm -rf "$W/jtrace" "$W/cov"
# 증거 스냅샷: 원본·카피북·데이터셋·입력·생성 Java·산출물·런타임 해시를 묶고 봉인한다 (콘솔이 "다시 확인 필요"를 계산)
IMG_ID="$(docker image inspect -f '{{.Id}}' "$IMAGE" 2>/dev/null || true)"
java -cp build/harness c2j.harness.Evidence "$W" "$PROG" "$NAME" "$OPTIONS" "$IMG_ID"
exit $CMP
