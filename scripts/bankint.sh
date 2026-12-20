#!/usr/bin/env bash
# 은행 이자 계산 샘플(samples/bankint) 전 과정: EBCDIC 원장 → ASCII → 원본 COBOL·변환 Java 실행 비교 → 결과를 EBCDIC 로 되돌림.
#
#  1. 카피북에서 레코드 배치를 뽑는다 (c2j.conv.Main layout)
#  2. EBCDIC(IBM037) 원장을 배치대로 ASCII 로 바꾼다 (c2j.rt.tools.CodePage).
#     독립 구현(Python 코덱 + 니블 계산, samples/bankint/tools/make_data.py)이 만든 기대본과 바이트 비교한다.
#  3. 같은 입력으로 GnuCOBOL 원본과 변환된 Java 를 실행해 SYSOUT·결과 파일·rc 를 비교한다 (scripts/verify.sh)
#  4. 양쪽 결과 파일을 EBCDIC 로 바꿔 비교하고, 다시 ASCII 로 되돌려 원래 바이트와 같은지 확인한다
#  → out/verify/INTCALC/<데이터셋>/report.md 끝에 EBCDIC 단계 결과를 붙인다
#
# 사용법: scripts/bankint.sh <데이터셋>   (samples/bankint/datasets/<데이터셋>/acctmast.ebc)
#   먼저 한 번: ./scripts/build.sh, python samples/bankint/tools/make_data.py
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
DS="$1"
APP=samples/bankint
SRC="$APP/datasets/$DS"
W="out/bankint/$DS"
# 데이터셋 폴더의 codepage 파일: "<EBCDIC 코드페이지> <ASCII 쪽 코드페이지>" (예: IBM933 MS949). 없으면 IBM037 ↔ ISO-8859-1
CP=IBM037
HOST=ISO-8859-1
# TARGET_JDK: 런타임 도구(CodePage)와 변환본을 이 JDK 로 돌린다 (verify.sh 와 같음)
TJAVA=java
[ -n "${TARGET_JDK:-}" ] && TJAVA="$TARGET_JDK/bin/java"
[ -f "$SRC/codepage" ] && read -r CP HOST < "$SRC/codepage"
rm -rf "$W"
mkdir -p "$W/input"

echo "== [EBCDIC 1/2] 레이아웃 추출과 원장 변환 ($CP → $HOST)"
java -cp build/converter c2j.conv.Main layout --src "$APP/cbl/INTCALC.cbl" --copy "$APP/cpy" --out "$W/layout"
set +e
"$TJAVA" -cp build/runtime c2j.rt.tools.CodePage to-ascii "$W/layout/ACCTMAST.layout.tsv" "$SRC/acctmast.ebc" "$W/input/acctmast.dat" "$CP" "$HOST" \
  | tee "$W/to-ascii.log"
rc=${PIPESTATUS[0]}
set -e
[ "$rc" = 0 ] || { echo "원장 변환에서 규칙에 맞지 않는 바이트 발견 (rc=$rc)"; exit 3; }
if cmp -s "$W/input/acctmast.dat" "$SRC/acctmast.expected"; then IN_SAME=일치; else IN_SAME=불일치; fi
echo "독립 기대본과 비교: $IN_SAME"
[ "$IN_SAME" = 일치 ] || exit 4
# 원장을 다시 EBCDIC 로: 한글 항목은 SO/SI 를 되살려 원래 바이트가 되어야 한다
"$TJAVA" -cp build/runtime c2j.rt.tools.CodePage to-ebcdic "$W/layout/ACCTMAST.layout.tsv" "$W/input/acctmast.dat" "$W/acctmast.back.ebc" "$CP" "$HOST" > "$W/ledger-back.log"
cmp -s "$W/acctmast.back.ebc" "$SRC/acctmast.ebc" && LEDGER_BACK=일치 || LEDGER_BACK=불일치
echo "원장 왕복(ASCII → $CP): $LEDGER_BACK"

APP="$APP" ./scripts/verify.sh INTCALC "$DS" "$W/input"
V="out/verify/INTCALC/$DS"

echo "== [EBCDIC 2/2] 결과 파일 ASCII → $CP 와 되돌림"
L="$W/layout/INTRSLT.layout.tsv"
for side in cobol java; do
  "$TJAVA" -cp build/runtime c2j.rt.tools.CodePage to-ebcdic "$L" "$V/$side/INTRSLT.dat" "$W/intrslt-$side.ebc" "$CP" "$HOST" > "$W/to-ebcdic-$side.log"
  "$TJAVA" -cp build/runtime c2j.rt.tools.CodePage to-ascii "$L" "$W/intrslt-$side.ebc" "$W/intrslt-$side.back" "$CP" "$HOST" > "$W/back-$side.log"
done
cmp -s "$W/intrslt-cobol.ebc" "$W/intrslt-java.ebc" && OUT_SAME=일치 || OUT_SAME=불일치
cmp -s "$W/intrslt-java.back" "$V/java/INTRSLT.dat" && BACK_SAME=일치 || BACK_SAME=불일치
recs=$(( $(wc -c < "$SRC/acctmast.ebc") / 68 ))
{
  echo
  echo "## EBCDIC 단계 ($CP ↔ $HOST)"
  echo
  echo "| 단계 | 결과 |"
  echo "|---|---|"
  echo "| 원장 $recs건 EBCDIC → ASCII (카피북 배치: 문자 $CP → $HOST, 존드 오버펀치, COMP-3 그대로) | 규칙 위반 0, 독립 기대본(Python·glibc iconv)과 바이트 $IN_SAME |"
  echo "| 원장을 다시 ASCII → $CP (문자 항목 SO/SI 복원) | 원래 EBCDIC 원장과 바이트 $LEDGER_BACK |"
  echo "| 결과 파일 ASCII → EBCDIC: 원본 COBOL 결과 vs 변환 Java 결과 | 바이트 $OUT_SAME |"
  echo "| EBCDIC 결과를 다시 ASCII 로 (왕복) | 원래 결과와 바이트 $BACK_SAME |"
} >> "$V/report.md"
echo "EBCDIC 결과 비교: $OUT_SAME, 왕복: $BACK_SAME"
echo "보고서: $V/report.md"
[ "$OUT_SAME" = 일치 ] && [ "$BACK_SAME" = 일치 ] && [ "$LEDGER_BACK" = 일치 ] && grep -q "결과: \*\*일치\*\*" "$V/report.md"
