#!/usr/bin/env bash
# CBACT04C 동등성 검증 (이전 사용법 유지). 범용 스크립트 scripts/verify.sh 를 부른다.
# 사용법: scripts/equivalence.sh <데이터셋 이름> <입력 폴더>   → out/verify/CBACT04C/<데이터셋>/report.md
exec "$(dirname "$0")/verify.sh" CBACT04C "$@"
