#!/usr/bin/env bash
# 배치 12본 중 동등성 검증에서 뺀 3본의 근거를 원본 컴파일러(GnuCOBOL 3.1.2, Docker)로 다시 만든다.
#   CBEXPORT·CBIMPORT: RECORD KEY 가 레코드 밖(WORKING-STORAGE) 항목이라 원본이 컴파일되지 않는다 → 원본 결함
#   CBSTM03A: 시작하자마자 PSA→TCB→TIOT 주소를 따라가다 SIGSEGV → 플랫폼 종속 (z/OS 제어 블록)
# 결과: docs/product/evidence/batch-classified.txt
set -uo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
OUT=docs/product/evidence/batch-classified.txt
WIN_ROOT="$(cygpath -m "$ROOT" 2>/dev/null || echo "$ROOT")"
mkdir -p "$(dirname "$OUT")"
MSYS_NO_PATHCONV=1 docker run --rm -v "$WIN_ROOT:/proj" -w /tmp c2j-gnucobol:3 bash -c '
  O="-fsign=EBCDIC -ftab-width=4 -fassign-clause=external -I /proj/vendor/carddemo/app/cpy"
  cobc --version | head -1
  echo "options: $O"
  for p in CBEXPORT CBIMPORT; do
    echo; echo "## $p: cobc -x"
    cobc -x $O -o $p /proj/vendor/carddemo/app/cbl/$p.cbl 2>&1
    echo "compile exit=$?"
  done
  echo; echo "## CBSTM03A: cobc -x (CBSTM03B 포함) 후 실행"
  cobc -x $O -o stm /proj/vendor/carddemo/app/cbl/CBSTM03A.cbl /proj/vendor/carddemo/app/cbl/CBSTM03B.cbl 2>&1
  echo "compile exit=$?"
  ./stm 2>&1
  echo "run exit=$?"
' 2>&1 | sed 's#/proj/##g' > "$OUT"
cat "$OUT"
