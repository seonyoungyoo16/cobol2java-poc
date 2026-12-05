#!/usr/bin/env bash
# 실행 중인 콘솔(8790)에서 인벤토리 화면이 쓰는 API 응답을 받아 data.js로 저장한다.
# 사용: console/design/table-filter/tools/snapshot.sh <아이디> <비밀번호>
set -euo pipefail
D="$(cd "$(dirname "$0")/.." && pwd)"; B=http://127.0.0.1:8790; J=$(mktemp)
curl -s -c "$J" -H 'Content-Type: application/json' -d "{\"id\":\"$1\",\"password\":\"$2\"}" $B/api/auth/login > "$J.login"
{
  echo "window.SNAP = {";
  for p in /api/auth/me /api/auth/hint /api/overview /api/approvals; do
    printf '  "%s": %s,\n' "$p" "$(curl -s -b "$J" $B$p)"
  done
  printf '  "/api/auth/login": %s\n};\n' "$(cat "$J.login")"
} > "$D/data.js"
rm -f "$J" "$J.login"
# 비밀번호·세션 토큰은 남기지 않는다
python - "$D/data.js" <<'PY'
import re, sys
p = sys.argv[1]; s = open(p, encoding='utf-8').read()
s = re.sub(r'"(password|csrf)":"[^"]*"', lambda m: '"' + m.group(1) + '":""', s)
open(p, 'w', encoding='utf-8').write(s)
PY
echo "wrote $D/data.js"
