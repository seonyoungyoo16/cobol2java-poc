#!/usr/bin/env bash
# NIST 회귀의 원본 쪽: GnuCOBOL 컨테이너 안에서 scripts/nist.sh 가 부른다.
# 사용법: nist-cobol.sh <src 폴더> <cobol 출력 폴더> <모듈...>
# 모듈마다 SUBRTN 을 모듈(.so)로, MAIN·STEP 을 실행 파일로 컴파일하고, 실행 단위(MAIN + 이어지는 STEP)를 같은 run/ 에서 차례로 실행한다.
# 단계마다 인쇄 파일 XXXXX055 → {단계}.prt, 표준 출력 → {단계}.out, 종료 코드 → {단계}.rc (Java 쪽 c2j.conv.Nist 와 같은 배치).
set -uo pipefail
SRC="$1"; OUT="$2"; shift 2
OPT="-fsign=EBCDIC -fassign-clause=external"
export SRC OUT OPT

compile_one() {  # $1 모듈 $2 프로그램 $3 역할
  local d="$OUT/$1/$2"; mkdir -p "$d"
  if [ "$3" = SUB ]; then
    cobc -m $OPT -I "$SRC/copy" -o "$OUT/$1/lib/$2.so" "$SRC/$1/$2.cbl" > "$d/compile.txt" 2>&1
  else
    cobc -x $OPT -I "$SRC/copy" -o "$d/prog" "$SRC/$1/$2.cbl" > "$d/compile.txt" 2>&1
  fi
  echo $? > "$d/compile.rc"
}
run_job() {  # $1 모듈 $2 첫 단계, 나머지 이어지는 단계
  local mod="$1" main="$2"; shift 2
  local run="$OUT/$mod/$main/run"; rm -rf "$run"; mkdir -p "$run"
  for s in "$main" "$@"; do
    if [ "$(cat "$OUT/$mod/$s/compile.rc" 2>/dev/null)" != 0 ]; then echo not-run > "$run/$s.rc"; break; fi
    local in=/dev/null; [ -f "$SRC/data/$s.txt" ] && in="$SRC/data/$s.txt"
    ( cd "$run" && COB_LIBRARY_PATH="$OUT/$mod/lib" FAKETIME="$FIXED_TIME" LD_PRELOAD=/usr/lib/x86_64-linux-gnu/faketime/libfaketime.so.1 \
        timeout 60 "$OUT/$mod/$s/prog" < "$in" > "$s.out" 2> "$s.err"; rc=$?; [ $rc = 124 ] && rc=timeout; echo $rc > "$s.rc" )
    [ -f "$run/XXXXX055" ] && mv "$run/XXXXX055" "$run/$s.prt"
  done
}
export -f compile_one run_job

for mod in "$@"; do
  rm -rf "$OUT/$mod"; mkdir -p "$OUT/$mod/lib"
  awk -F'\t' -v m="$mod" 'NR>1 && $2==m {print $2" "$1" "$3}' "$SRC/programs.tsv" \
    | xargs -P 4 -L 1 bash -c 'compile_one "$@"' _
  awk -F'\t' -v m="$mod" 'NR>1 && $2==m && $3=="MAIN" {print $1}' "$SRC/programs.tsv" | while read -r main; do
    # xargs -L 는 공백으로 끝나는 줄을 다음 줄과 잇는다: 끝 공백 없이 쓴다
    steps=$(awk -F'\t' -v m="$mod" -v p="$main" 'NR>1 && $2==m && $3=="STEP" && $4==p {printf " %s", $1}' "$SRC/programs.tsv")
    echo "$mod $main$steps"
  done | xargs -P 4 -L 1 bash -c 'run_job "$@"' _
  echo "cobol $mod: $(awk -F'\t' -v m="$mod" 'NR>1 && $2==m' "$SRC/programs.tsv" | wc -l) programs"
done
