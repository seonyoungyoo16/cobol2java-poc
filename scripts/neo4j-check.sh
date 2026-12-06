#!/usr/bin/env bash
# 의존성 그래프 Neo4j 적재 확인 (Docker 필요, 이미지 neo4j:5-community 약 1GB).
# CardDemo 전체(JCL·PROC·COBOL·DB2 모듈)를 내보낸 뒤 Neo4j 5에 graph.cypher 와 load-csv.cypher 로 각각 적재해
#  1) 노드·관계 수가 CSV 행 수와 같은지, 2) 두 방식의 종류별 개수가 같은지, 3) 전략 질의 예 4개가 오류 없이 도는지 본다.
# 사용법: scripts/neo4j-check.sh   (빌드는 scripts/build.sh 또는 scripts/test.sh 가 먼저)
# 컨테이너는 포트를 열지 않고(docker exec 로만 접근) 끝나면 지운다.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
OUT=out/graph
NAME=c2j-neo4j-check
D=vendor/carddemo/app/app-transaction-type-db2

java -cp build/converter c2j.conv.DepGraph --out "$OUT" \
  --cobol vendor/carddemo/app/cbl "$D/cbl" \
  --jcl vendor/carddemo/app/jcl vendor/carddemo/app/proc "$D/jcl" \
  --copy vendor/carddemo/app/cpy vendor/carddemo/app/cpy-bms "$D/cpy" "$D/dcl" \
  --catalog console/catalog.ko.tsv | head -1

# CSV 행 수 (머리글 제외, 따옴표 안 줄바꿈 없음)
NODES=$(($(wc -l < "$OUT/nodes.csv") - 1))
EDGES=$(($(wc -l < "$OUT/relationships.csv") - 1))

HOSTDIR="$ROOT/$OUT"
command -v cygpath >/dev/null && HOSTDIR="$(cygpath -w "$HOSTDIR")"
docker rm -f "$NAME" >/dev/null 2>&1 || true
trap 'docker rm -f "$NAME" >/dev/null 2>&1 || true' EXIT
MSYS_NO_PATHCONV=1 docker run -d --name "$NAME" -e NEO4J_AUTH=none -v "$HOSTDIR:/import:ro" neo4j:5-community >/dev/null
for _ in $(seq 1 90); do
  docker exec "$NAME" cypher-shell "RETURN 1" >/dev/null 2>&1 && break
  sleep 2
done

q() { MSYS_NO_PATHCONV=1 docker exec "$NAME" cypher-shell --format plain "$@"; }
COUNTS="MATCH (n:Node) RETURN n.kind AS kind, count(*) AS c ORDER BY kind; MATCH ()-[r]->() RETURN type(r) AS t, count(*) AS c ORDER BY t;"
fail=0
load() { # $1 = 스크립트 파일
  q "MATCH (n) DETACH DELETE n" >/dev/null
  q -f "/import/$1" >/dev/null
  local n e
  n=$(q "MATCH (n:Node) RETURN count(n)" | tail -1)
  e=$(q "MATCH ()-[r]->() RETURN count(r)" | tail -1)
  if [[ "$n" == "$NODES" && "$e" == "$EDGES" ]]; then
    echo "  ✔ $1: 노드 $n, 관계 $e (CSV와 같음)"
  else
    echo "  ✘ $1: 노드 $n/$NODES, 관계 $e/$EDGES"; fail=1
  fi
  q "$COUNTS" > "$OUT/neo4j-$1.counts"
}

echo "Neo4j $(q 'CALL dbms.components() YIELD versions RETURN versions[0]' | tail -1)"
load graph.cypher
load load-csv.cypher
if diff -q "$OUT/neo4j-graph.cypher.counts" "$OUT/neo4j-load-csv.cypher.counts" >/dev/null; then
  echo "  ✔ 두 방식의 종류별 노드·관계 수가 같다"
else
  echo "  ✘ 두 방식의 종류별 개수가 다르다"; diff "$OUT/neo4j-graph.cypher.counts" "$OUT/neo4j-load-csv.cypher.counts" || true; fail=1
fi

# 스크립트 끝 주석의 전략 질의 예를 꺼내 실행한다 (// 를 떼고 ; 까지 한 질의)
i=0
while IFS= read -r query; do
  i=$((i + 1))
  if rows=$(q "$query" 2>&1); then
    echo "  ✔ 질의 예 $i: $(($(printf '%s\n' "$rows" | wc -l) - 1))행"
  else
    echo "  ✘ 질의 예 $i: $rows"; fail=1
  fi
done < <(awk '/전환 전략 질의 예/{f=1;next} f && /^\/\/ [0-9]+\)/{next} f && /^\/\/ /{sub(/^\/\/ +/,""); buf=buf" "$0; if ($0 ~ /;$/){print buf; buf=""}}' "$OUT/load-csv.cypher")

[[ $i -ge 4 ]] || { echo "  ✘ 질의 예를 찾지 못했다 ($i개)"; fail=1; }
[[ $fail == 0 ]] && echo "모두 통과" || { echo "실패"; exit 1; }
