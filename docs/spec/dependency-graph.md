# 의존성 그래프 명세

- 구현: `converter/src/main/java/c2j/conv/DepGraph.java`, 한글 설명 `converter/.../Catalog.java` + `console/catalog.ko.tsv`
- 화면: 콘솔 메뉴 "의존성 지도" (`#/graph`), API `GET /api/graph`, 내보내기 `GET /api/graph/export?format=cypher|zip`
- 검증: `tests/.../conv/DepGraphTest.java`(7), `tests/.../console/GraphApiTest.java`(3), `tests/e2e/graph.e2e.cjs`(11)

## 1. 목적

전환 순서를 정하고 영향 범위를 보기 위해, 소스에서 다음을 정적으로 뽑는다.

- 배치: JCL Job → Step → 실행 프로그램 → 읽고 쓰는 데이터셋
- 프로그램 사이: CALL(정적·동적), CICS LINK·XCTL
- 공유 정의: COPY 카피북
- DB: `EXEC SQL`의 테이블과 연산

변환기 파서와 따로 도는 가벼운 토큰 스캐너를 쓴다. 그래서 변환기가 아직 못 다루는 온라인(CICS)·DB2 프로그램도 지도에 들어간다.

## 2. 모델

### 노드

| 종류 (`kind`) | Neo4j 레이블 | id | 출처 |
|---|---|---|---|
| JOB | `Job` | `job:<이름>` | JCL `//X JOB` (없으면 파일 이름) |
| STEP | `Step` | `step:<Job>.<Step>` | `EXEC PGM=` / `EXEC <PROC>` 펼친 결과 |
| PROGRAM | `Program` | `pgm:<이름>` | COBOL `PROGRAM-ID`. 소스가 없으면 `missing=true` |
| UTILITY | `Utility` | `pgm:<이름>` | IDCAMS, SORT, IEBGENER, IEFBR14, IKJEFT01 등 시스템 유틸리티 |
| COPYBOOK | `Copybook` | `cpy:<이름>` | `COPY x` |
| DATASET | `Dataset` | `ds:<DSN>`, 임시 `ds:<Job>:&&X`, 미연결 `file:<DD>` | DD 문, CICS 파일 이름 |
| TABLE | `Table` | `tbl:<스키마.테이블>` | `EXEC SQL` |

모든 노드는 공통 레이블 `Node`와 `id` 유일 제약을 가진다. 속성: `name`, `title`·`summary`(한글 설명), `file`, `lines`, `online`, `sql`, `missing`, `unbound`.

### 관계

| 유형 | 방향 | 주요 속성 |
|---|---|---|
| `CONTAINS` | Job → Step | `order` |
| `EXECUTES` | Step → Program/Utility | `via`(`DSN RUN`: TSO `IKJEFT01` 안의 `DSN RUN PROGRAM(X)`) |
| `CALLS` | Program → Program | `kind` = `static` / `dynamic` / `cics-link` / `cics-xctl`, `via`(동적일 때 변수), `candidate`(리터럴로 추정한 후보), `line` |
| `INCLUDES` | Program → Copybook | |
| `READS` / `WRITES` / `UPDATES` | Program → Dataset/Table | `dd`, `job`, `step`, `disp`, `generation`(+1 등), `ops`(SQL 연산) |
| `USES` | Step → Dataset | 프로그램 파일로 묶이지 않은 DD(유틸리티 입력 등) |

## 3. 추출 규칙

| 대상 | 규칙 |
|---|---|
| COBOL 형식 | 고정 형식 8~72열. 주석(7열 `*`·`/`)과 일련번호는 버린다 |
| 파일 | `SELECT f ASSIGN TO dd` + `OPEN INPUT/OUTPUT/I-O/EXTEND f` → READS/WRITES/UPDATES. 실제 데이터셋은 이 프로그램을 실행하는 Step의 같은 DD로 잇는다 |
| 서브프로그램 파일 | 정적 CALL로 불린 프로그램의 DD는 부른 프로그램의 Step DD로 잇는다(예: CBSTM03B → CREASTMT Job) |
| 동적 CALL | `CALL 변수`: 그 변수의 `VALUE '리터럴'`과 `MOVE '리터럴' TO 변수`를 모아 후보로 낸다. 확정은 하지 않는다 |
| CICS | `EXEC CICS LINK/XCTL PROGRAM(x)`, `READ/WRITE/REWRITE/DELETE/STARTBR... FILE(x)`. 변수면 VALUE 리터럴로 푼다 |
| SQL | `EXEC SQL ... END-EXEC` 안의 `FROM/JOIN/INTO/UPDATE/DELETE FROM` 뒤 테이블. SELECT → READS, INSERT → WRITES, UPDATE/DELETE → UPDATES |
| JCL | 이어짐 줄(끝 `,`), 인스트림 데이터(`DD *` ~ `/*`), PROC 펼치기(`PSTEP.DD` 재정의, 인스트림 PROC/PEND), DSN 세대 접미사, DISP |

## 4. 분석

| 항목 | 정의 |
|---|---|
| 웨이브 | 소스가 있는 프로그램만 센다. 다른 소스 프로그램을 부르지 않으면 1, 아니면 부르는 대상 웨이브의 최대 + 1. CICS XCTL은 화면 이동이라 제외한다(넣으면 순환이 생긴다) |
| 카피북 영향 | 카피북마다 쓰는 프로그램 수. 전체 프로그램의 40%(최소 3개) 이상이 쓰면 "공통" |
| 묶음 | 정적 CALL과 공통이 아닌 카피북 공유로 union-find. 같이 옮기는 편이 나은 후보 |
| 확인 필요 | 동적 CALL, 소스 없는 호출 대상, DD에 연결되지 않은 파일, JCL이 실행하지만 소스가 없는 프로그램 |

CardDemo 결과(전체 JCL·PROC·COBOL, DB2 모듈 포함): Job 41, Step 112, 프로그램 39, 유틸리티 9, 카피북 54, 데이터셋 86, 테이블 1(노드 342), 관계 762.

같은 Job 안에 단계 이름이 겹치면(DEFCUST의 `STEP05` 두 번) 두 번째부터 id에 순번을 붙인다(`step:DEFCUST.STEP05#2`). 화면 이름은 원래 이름 그대로다.

## 5. Neo4j 적재

내보내기 zip에는 `nodes.csv`, `relationships.csv`, `load-csv.cypher`, `graph.cypher`가 들어 있다.

- `graph.cypher`: 데이터를 직접 담은 UNWIND·MERGE 스크립트. `cypher-shell -f graph.cypher`
- `load-csv.cypher`: CSV 두 개를 Neo4j `import` 폴더에 두고 실행. APOC 없이 `FOREACH (CASE ...)`로 레이블과 관계 유형을 붙인다. 관계는 `relationships.csv`의 `key` 열(두 스크립트가 같은 값)로 MERGE하므로 다시 실행해도 늘지 않는다. 빈 칸은 속성으로 남기지 않는다
- 두 스크립트 끝에 전략 질의 예(말단 프로그램, 카피북 영향, 동적 호출, Job 끝에서 끝까지)가 주석으로 있다

명령줄로도 만든다.

```bash
D=vendor/carddemo/app/app-transaction-type-db2
java -cp build/converter c2j.conv.DepGraph --out out/graph \
  --cobol vendor/carddemo/app/cbl $D/cbl \
  --jcl vendor/carddemo/app/jcl vendor/carddemo/app/proc $D/jcl \
  --copy vendor/carddemo/app/cpy vendor/carddemo/app/cpy-bms $D/cpy $D/dcl \
  --catalog console/catalog.ko.tsv
```

### 적재 확인 (2026-12-07)

`scripts/neo4j-check.sh`: CardDemo 전체를 내보내고 Neo4j Community 5.26.34 컨테이너(포트를 열지 않음)에 두 스크립트로 각각 적재한다.

| 확인 | 결과 |
|---|---|
| `graph.cypher` 적재 | 노드 342, 관계 762 = CSV 행 수 |
| `load-csv.cypher` 적재 | 노드 342, 관계 762, 종류별 개수도 `graph.cypher`와 같음 |
| 질의 예 1 (말단 프로그램) | 31행. CBSTM03B·CSUTLDTC·COSGN00C 포함, CBSTM03A·CORPT00C 제외 |
| 질의 예 2~4 (카피북 영향, 동적 호출, INTCALC 경로) | 오류 없이 결과가 나옴. 동적 호출 후보 관계 26건, INTCALC는 CBACT04C의 데이터셋 5개까지 이어짐 |

이 확인에서 고친 것: 질의 예 1의 `ORDER BY`가 집계 뒤에 없는 변수를 써서 Neo4j가 거부하던 것, LOAD CSV가 관계에 빈 문자열 속성(`dd: ""` 등)을 남기던 것, DEFCUST의 같은 이름 두 단계가 한 노드로 합쳐지던 것.

## 6. 한글 설명 카탈로그

`console/catalog.ko.tsv`: `종류<TAB>ID<TAB>업무 기능<TAB>설명`. 종류는 `PROGRAM` 또는 `JOB`. 카탈로그에 없으면 소스 머리말의 `Function :` 주석을 쓴다(화면에는 "원문"으로 따로 보인다). CardDemo 온라인 화면의 설명은 소스 머리말과 화면 정의를 읽고 쓴 것이라 업무 담당자 확인이 필요하다.

## 7. 한계

- 카피북은 펼치지 않는다. 카피북 안의 CALL·SQL·COPY는 잡히지 않는다.
- 동적 CALL은 후보만 낸다. 실행 중에 정해지는 값(파일에서 읽은 프로그램 이름 등)은 알 수 없다.
- JCL 기호 변수(`&HLQ` 등)는 풀지 않는다. DSN에 그대로 남아, 같은 데이터셋이 다른 이름으로 보일 수 있다. 스케줄러(Job 사이 선후 관계)는 읽지 않는다.
- Neo4j 확인은 Community 5.26.34(Docker `neo4j:5-community`) 한 버전에서만 했다. 4.x·Enterprise·Aura는 확인하지 않았다.
